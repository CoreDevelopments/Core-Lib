package dev.core.impl.module;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.multiplayer.ClientLevel;

import dev.core.api.CoreLib;
import dev.core.api.CoreLogger;
import dev.core.api.config.Config;
import dev.core.api.event.Events;
import dev.core.api.module.Module;
import dev.core.api.module.ModuleCategory;
import dev.core.api.module.ModuleDescriptor;
import dev.core.api.module.ModuleRegistry;
import dev.core.api.module.ModuleStatus;
import dev.core.api.notify.NotificationType;
import dev.core.impl.config.ConfigImpl;
import dev.core.impl.config.ConfigRegistryImpl;
import dev.core.impl.notify.NotifierImpl;
import dev.core.impl.util.Io;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The host: registration, persisted state, dependency checks and crash
 * isolation for every module.
 */
public final class ModuleRegistryImpl implements ModuleRegistry {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/Modules");

	private final ConfigRegistryImpl configs;
	private final Events events;
	private final NotifierImpl notifier;
	private final Path file = Io.baseDir().resolve("modules.json");

	private final Map<String, ModuleRuntime> runtimes = new LinkedHashMap<>();
	private final Map<String, Integer> slots = new LinkedHashMap<>();
	private final List<String> order = new ArrayList<>();
	private volatile boolean[] flags = new boolean[0];
	private volatile boolean[] errors = new boolean[0];
	private final Map<String, Boolean> storedEnabled = new LinkedHashMap<>();
	private final Map<String, Long> storedLastUsed = new LinkedHashMap<>();
	private boolean autoDisableOnCrash = true;
	private boolean finished;
	private boolean loading;
	private @Nullable String registrationOwner;
	private ScheduledFuture<?> pendingSave;

	public ModuleRegistryImpl(ConfigRegistryImpl configs, Events events, NotifierImpl notifier) {
		this.configs = configs;
		this.events = events;
		this.notifier = notifier;
		load();
	}

	private void load() {
		JsonObject json = Io.readObject(file);

		if (json == null) {
			return;
		}

		autoDisableOnCrash = !json.has("auto_disable_on_crash") || json.get("auto_disable_on_crash").getAsBoolean();

		if (json.has("enabled") && json.get("enabled").isJsonObject()) {
			for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("enabled").entrySet()) {
				storedEnabled.put(entry.getKey(), entry.getValue().getAsBoolean());
			}
		}

		if (json.has("last_used") && json.get("last_used").isJsonObject()) {
			for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("last_used").entrySet()) {
				storedLastUsed.put(entry.getKey(), entry.getValue().getAsLong());
			}
		}
	}

	// ------------------------------------------------------------------
	// Registration
	// ------------------------------------------------------------------

	@Override
	public void register(Module module) {
		if (module == null) {
			LOGGER.error("A null module was registered");
			return;
		}

		ModuleDescriptor descriptor;

		try {
			descriptor = module.descriptor();
		} catch (Throwable throwable) {
			LOGGER.error("A module crashed while reading its descriptor", throwable);
			return;
		}

		if (descriptor == null || descriptor.id() == null || descriptor.id().isBlank()) {
			LOGGER.error("A module was registered without an id");
			return;
		}

		String id = descriptor.id();

		if (runtimes.containsKey(id)) {
			LOGGER.warn("Module '{}' is already registered; ignoring the duplicate from {}", id, module.getClass().getName());
			return;
		}

		long start = System.nanoTime();
		int slot = flags.length;
		boolean[] grown = new boolean[slot + 1];
		boolean[] grownErrors = new boolean[slot + 1];
		System.arraycopy(flags, 0, grown, 0, slot);
		System.arraycopy(errors, 0, grownErrors, 0, slot);
		flags = grown;
		errors = grownErrors;
		slots.put(id, slot);

		boolean enabled = storedEnabled.getOrDefault(id, descriptor.enabledByDefault());
		grown[slot] = enabled;

		ModuleRuntime runtime = new ModuleRuntime(module, descriptor, slot, enabled, storedLastUsed.getOrDefault(id, 0L), registrationOwner);
		runtimes.put(id, runtime);
		order.add(id);

		loading = true;

		try {
			Config config = module.config();

			if (config instanceof ConfigImpl impl) {
				impl.setOwnerCallback(settingId -> runCallback(runtime, "onSettingsChanged", module::onSettingsChanged));
				runtime.config = config;
			} else if (config != null) {
				runtime.config = config;
			}
		} catch (Throwable throwable) {
			handleCrash(runtime, "config", throwable);
		} finally {
			loading = false;
		}

		runtime.loadMicros = Math.max(1L, (System.nanoTime() - start) / 1000L);

		if (finished) {
			if (runtime.enabled) {
				runCallback(runtime, "onEnable", module::onEnable);
			}
		}

		saveLater();
	}

	/**
	 * Sets the Fabric mod id that owns modules registered after this call. The
	 * host sets it around each {@code corelib} entrypoint call and clears it with
	 * {@code null} afterwards, so modules registered from code have no owner.
	 */
	public void setRegistrationOwner(@Nullable String modId) {
		registrationOwner = modId;
	}

	/** Called once on the first client tick, after all entrypoints ran. */
	public void finishSetup() {
		if (finished) {
			return;
		}

		finished = true;

		for (ModuleRuntime runtime : runtimes.values()) {
			if (runtime.enabled && runtime.error == null) {
				runCallback(runtime, "onEnable", runtime.module::onEnable);
			}
		}
	}

	// ------------------------------------------------------------------
	// State changes
	// ------------------------------------------------------------------

	@Override
	public boolean setEnabled(String id, boolean enabled) {
		return setEnabledInternal(id, enabled, true, true, 0);
	}

	private boolean setEnabledInternal(String id, boolean enabled, boolean notify, boolean checkDependencies, int depth) {
		ModuleRuntime runtime = runtimes.get(id);

		if (runtime == null) {
			if (notify) {
				LOGGER.warn("Cannot toggle unknown module '{}'", id);
			}

			return false;
		}

		boolean hadError = runtime.error != null;
		boolean effectiveBefore = runtime.enabled && !hadError;

		if (hadError && enabled) {
			// A crashed module becomes healthy again when the player re-enables it.
			runtime.error = null;
			runtime.cachedStatus = null;
			writeErrorFlag(runtime.slot, false);
		}

		if (runtime.enabled == enabled) {
			return false;
		}

		if (enabled && checkDependencies && depth < 8) {
			for (String dependency : runtime.descriptor.requires()) {
				if (!runtimes.containsKey(dependency)) {
					runtime.error = "Missing dependency: " + dependency;
					runtime.cachedStatus = null;
					writeErrorFlag(runtime.slot, true);
					notifyError(runtime, "Missing dependency '" + dependency + "'");
					saveLater();
					return false;
				}

				if (!isEnabled(dependency)) {
					setEnabledInternal(dependency, true, notify, true, depth + 1);

					if (!isEnabled(dependency)) {
						notifyError(runtime, "Requires '" + dependency + "'");
						return false;
					}
				}
			}
		}

		runtime.enabled = enabled;
		runtime.lastUsed = System.currentTimeMillis();
		runtime.cachedStatus = null;
		writeFlag(runtime.slot, enabled);
		runtime.reloadPending = runtime.descriptor.requiresReload();

		if (enabled) {
			runCallback(runtime, "onEnable", runtime.module::onEnable);
		} else if (!hadError) {
			runCallback(runtime, "onDisable", runtime.module::onDisable);
		}

		// Events and notifications follow the effective state (enabled and healthy), so a
		// crash during a toggle is reported once by handleCrash and never fires twice.
		boolean effectiveAfter = runtime.enabled && runtime.error == null;

		if (effectiveBefore != effectiveAfter) {
			fireToggled(runtime, effectiveAfter);

			if (notify) {
				try {
					notifier.show(
						effectiveAfter ? NotificationType.SUCCESS : NotificationType.INFO,
						runtime.descriptor.name() + (effectiveAfter ? " enabled" : " disabled"),
						runtime.descriptor.description()
					);
				} catch (Throwable throwable) {
					LOGGER.warn("Could not show a toggle notification", throwable);
				}
			}
		}

		saveLater();
		return effectiveBefore != effectiveAfter;
	}

	@Override
	public boolean toggle(String id) {
		ModuleRuntime runtime = runtimes.get(id);

		if (runtime == null) {
			return false;
		}

		setEnabled(id, !runtime.enabled);
		return isEnabled(id);
	}

	private void writeFlag(int slot, boolean value) {
		boolean[] current = flags;

		if (slot >= 0 && slot < current.length) {
			current[slot] = value;
		}
	}

	private void writeErrorFlag(int slot, boolean value) {
		boolean[] current = errors;

		if (slot >= 0 && slot < current.length) {
			current[slot] = value;
		}
	}

	/** Applies enabled states from a profile without notifications or dependency checks. */
	public void applyProfileStates(Map<String, Boolean> states) {
		for (Map.Entry<String, Boolean> entry : states.entrySet()) {
			ModuleRuntime runtime = runtimes.get(entry.getKey());

			if (runtime != null && !entry.getValue() && runtime.enabled) {
				setEnabledInternal(entry.getKey(), false, false, false, 0);
			}
		}

		for (Map.Entry<String, Boolean> entry : states.entrySet()) {
			ModuleRuntime runtime = runtimes.get(entry.getKey());

			if (runtime != null && entry.getValue() && !runtime.enabled) {
				setEnabledInternal(entry.getKey(), true, false, false, 0);
			}
		}

		saveNow();
	}

	// ------------------------------------------------------------------
	// Crash isolation
	// ------------------------------------------------------------------

	private boolean runCallback(ModuleRuntime runtime, String phase, Runnable action) {
		if (runtime.crashing) {
			return true;
		}

		try {
			action.run();
			return true;
		} catch (Throwable throwable) {
			handleCrash(runtime, phase, throwable);
			return false;
		}
	}

	private void handleCrash(ModuleRuntime runtime, String phase, Throwable throwable) {
		runtime.crashing = true;

		try {
			String message = throwable.getClass().getSimpleName() + (throwable.getMessage() == null ? "" : ": " + throwable.getMessage());

			if (message.length() > 160) {
				message = message.substring(0, 157) + "...";
			}

			boolean wasEffective = runtime.enabled && runtime.error == null;
			runtime.error = message;
			runtime.cachedStatus = null;
			writeErrorFlag(runtime.slot, true);
			runtime.logger.error("Module '{}' crashed in {} ({}): {}", runtime.descriptor.id(), phase, autoDisableOnCrash ? "disabled" : "left enabled", message, throwable);

			if (autoDisableOnCrash) {
				runtime.enabled = false;
				runtime.reloadPending = false;
				writeFlag(runtime.slot, false);
			}

			if (wasEffective) {
				// Effective on -> off transition (crash in onEnable, onTick, onHudRender, ...).
				// setEnabledInternal covers the remaining case (a crash in onDisable).
				fireToggled(runtime, false);
			}

			try {
				notifier.show(NotificationType.ERROR, runtime.descriptor.name() + " crashed", message, 6000);
			} catch (Throwable ignored) {
			}

			saveLater();
		} finally {
			runtime.crashing = false;
		}
	}

	private void fireToggled(ModuleRuntime runtime, boolean enabled) {
		try {
			events.moduleToggled().invoker().onToggled(runtime.module, enabled);
		} catch (Throwable throwable) {
			LOGGER.error("A ModuleToggledEvent listener failed", throwable);
		}
	}

	private void notifyError(ModuleRuntime runtime, String message) {
		LOGGER.warn("Cannot enable module '{}': {}", runtime.descriptor.id(), message);
		notifier.show(NotificationType.WARNING, runtime.descriptor.name() + " cannot enable", message);
	}

	// ------------------------------------------------------------------
	// Tick and world callbacks
	// ------------------------------------------------------------------

	public void tick() {
		for (ModuleRuntime runtime : runtimes.values()) {
			if (runtime.enabled && runtime.error == null) {
				runCallback(runtime, "onTick", runtime.module::onTick);
			}
		}
	}

	public void renderHud(net.minecraft.client.gui.GuiGraphics graphics, net.minecraft.client.DeltaTracker delta) {
		for (ModuleRuntime runtime : runtimes.values()) {
			if (runtime.enabled && runtime.error == null) {
				runCallback(runtime, "onHudRender", () -> runtime.module.onHudRender(graphics, delta));
			}
		}
	}

	public void onWorldJoin(ClientLevel level) {
		for (ModuleRuntime runtime : runtimes.values()) {
			if (runtime.enabled && runtime.error == null) {
				runCallback(runtime, "onWorldJoin", () -> runtime.module.onWorldJoin(level));
			}
		}
	}

	public void onWorldLeave() {
		for (ModuleRuntime runtime : runtimes.values()) {
			if (runtime.enabled && runtime.error == null) {
				runCallback(runtime, "onWorldLeave", runtime.module::onWorldLeave);
			}
		}
	}

	// ------------------------------------------------------------------
	// Persistence
	// ------------------------------------------------------------------

	private JsonObject toJson() {
		JsonObject root = new JsonObject();
		root.addProperty("schema", 1);
		root.addProperty("auto_disable_on_crash", autoDisableOnCrash);
		JsonObject enabled = new JsonObject();
		JsonObject lastUsed = new JsonObject();

		for (ModuleRuntime runtime : runtimes.values()) {
			enabled.addProperty(runtime.descriptor.id(), runtime.enabled);
			lastUsed.addProperty(runtime.descriptor.id(), runtime.lastUsed);
		}

		root.add("enabled", enabled);
		root.add("last_used", lastUsed);
		return root;
	}

	@Override
	public void save() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
			pendingSave = null;
		}

		Io.writeAsync(file, toJson());
	}

	public void saveNow() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
			pendingSave = null;
		}

		Io.writeAsync(file, toJson());
	}

	private void saveLater() {
		if (loading) {
			return;
		}

		if (pendingSave != null) {
			pendingSave.cancel(false);
		}

		pendingSave = Io.executor().schedule(this::save, 300L, TimeUnit.MILLISECONDS);
	}

	// ------------------------------------------------------------------
	// Queries
	// ------------------------------------------------------------------

	@Override
	public boolean isRegistered(String id) {
		return runtimes.containsKey(id);
	}

	@Override
	public Optional<Module> find(String id) {
		ModuleRuntime runtime = runtimes.get(id);
		return runtime == null ? Optional.empty() : Optional.of(runtime.module);
	}

	@Override
	public Module get(String id) {
		ModuleRuntime runtime = runtimes.get(id);

		if (runtime == null) {
			throw new IllegalArgumentException("Unknown module: " + id);
		}

		return runtime.module;
	}

	@Override
	public List<Module> all() {
		List<Module> list = new ArrayList<>(order.size());

		for (String id : order) {
			ModuleRuntime runtime = runtimes.get(id);

			if (runtime != null) {
				list.add(runtime.module);
			}
		}

		return list;
	}

	@Override
	public List<Module> byCategory(ModuleCategory category) {
		List<Module> list = new ArrayList<>();

		for (ModuleRuntime runtime : runtimes.values()) {
			if (runtime.descriptor.category() == category) {
				list.add(runtime.module);
			}
		}

		return list;
	}

	@Override
	@Nullable
	public String owner(String moduleId) {
		ModuleRuntime runtime = runtimes.get(moduleId);
		return runtime == null ? null : runtime.owner;
	}

	@Override
	public boolean isEnabled(String id) {
		Integer slot = slots.get(id);

		if (slot == null) {
			return false;
		}

		boolean[] current = flags;
		boolean[] errorFlags = errors;
		return slot < current.length && current[slot] && (slot >= errorFlags.length || !errorFlags[slot]);
	}

	@Override
	public ModuleStatus status(String id) {
		ModuleRuntime runtime = runtimes.get(id);

		if (runtime == null) {
			return new ModuleStatus(false, false, null, 0L);
		}

		// Cached so hot render paths can read status without allocating; cleared on every change.
		ModuleStatus cached = runtime.cachedStatus;

		if (cached == null) {
			cached = new ModuleStatus(runtime.enabled, runtime.reloadPending, runtime.error, runtime.lastUsed);
			runtime.cachedStatus = cached;
		}

		return cached;
	}

	@Override
	@Nullable
	public Config config(String id) {
		ModuleRuntime runtime = runtimes.get(id);
		return runtime == null ? null : runtime.config;
	}

	@Override
	public long loadTimeMicros(String id) {
		ModuleRuntime runtime = runtimes.get(id);
		return runtime == null ? 0L : runtime.loadMicros;
	}

	@Override
	public void clearReloadPending(String id) {
		ModuleRuntime runtime = runtimes.get(id);

		if (runtime != null) {
			runtime.reloadPending = false;
			runtime.cachedStatus = null;
		}
	}

	@Override
	public int count() {
		return runtimes.size();
	}

	public List<String> ids() {
		return new ArrayList<>(order);
	}

	public Map<String, Boolean> snapshotEnabled() {
		Map<String, Boolean> map = new LinkedHashMap<>();

		for (ModuleRuntime runtime : runtimes.values()) {
			map.put(runtime.descriptor.id(), runtime.enabled);
		}

		return map;
	}

	public boolean autoDisableOnCrash() {
		return autoDisableOnCrash;
	}

	public void setAutoDisableOnCrash(boolean value) {
		autoDisableOnCrash = value;
		saveLater();
	}

	public @Nullable String error(String id) {
		ModuleRuntime runtime = runtimes.get(id);
		return runtime == null ? null : runtime.error;
	}

	public boolean reloadPending(String id) {
		ModuleRuntime runtime = runtimes.get(id);
		return runtime != null && runtime.reloadPending;
	}

	public ModuleDescriptor descriptor(String id) {
		ModuleRuntime runtime = runtimes.get(id);
		return runtime == null ? null : runtime.descriptor;
	}

	@Nullable
	public String coreVersion() {
		try {
			return net.fabricmc.loader.api.FabricLoader.getInstance()
				.getModContainer(CoreLib.MOD_ID)
				.map(container -> container.getMetadata().getVersion().getFriendlyString())
				.orElse("dev");
		} catch (Throwable throwable) {
			return "dev";
		}
	}

	private static final class ModuleRuntime {
		private final Module module;
		private final ModuleDescriptor descriptor;
		private final int slot;
		private final CoreLogger logger;
		private final @Nullable String owner;
		private volatile boolean enabled;
		private volatile @Nullable String error;
		private volatile boolean reloadPending;
		private volatile @Nullable ModuleStatus cachedStatus;
		private long lastUsed;
		private long loadMicros;
		private @Nullable Config config;
		private boolean crashing;

		private ModuleRuntime(Module module, ModuleDescriptor descriptor, int slot, boolean enabled, long lastUsed, @Nullable String owner) {
			this.module = module;
			this.descriptor = descriptor;
			this.slot = slot;
			this.enabled = enabled;
			this.lastUsed = lastUsed;
			this.owner = owner;
			this.logger = CoreLogger.forModule(descriptor.id());
		}
	}
}
