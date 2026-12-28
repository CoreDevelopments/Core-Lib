package dev.core.impl.keybind;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.core.api.CoreLib;
import dev.core.api.keybind.Bind;
import dev.core.api.keybind.Keybind;
import dev.core.api.keybind.KeybindManager;
import dev.core.impl.util.Io;

/** Stores binds, mirrors them to vanilla Controls and debounces saves. */
public final class KeybindManagerImpl implements KeybindManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/Keybinds");
	/** Minecraft Controls category that holds every Core Lib mirror row (label: key.category.core-lib.corelib). */
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(CoreLib.MOD_ID, "corelib"));

	private final Map<String, KeybindImpl> binds = new LinkedHashMap<>();
	private final Set<KeyMapping> mirrors = Collections.newSetFromMap(new IdentityHashMap<>());
	private final Path file = Io.baseDir().resolve("keybinds.json");
	private boolean mirrorInVanilla = true;
	private boolean mirrorSyncStarted;
	private boolean vanillaOptionsDirty;
	private @Nullable KeybindImpl capturing;
	private @Nullable ScheduledFuture<?> pendingSave;
	private boolean loading;
	private final Map<String, StoredBind> storedBinds = new LinkedHashMap<>();

	public KeybindManagerImpl() {
		load();
	}

	private void load() {
		loading = true;

		try {
			JsonObject json = Io.readObject(file);

			if (json == null) {
				return;
			}

			mirrorInVanilla = !json.has("mirror") || json.get("mirror").getAsBoolean();
			JsonObject stored = json.has("binds") && json.get("binds").isJsonObject() ? json.getAsJsonObject("binds") : new JsonObject();

			for (Map.Entry<String, JsonElement> entry : stored.entrySet()) {
				if (!entry.getValue().isJsonObject()) {
					continue;
				}

				JsonObject object = entry.getValue().getAsJsonObject();
				storedBinds.put(entry.getKey(), new StoredBind(
					Bind.parse(object.has("bind") ? object.get("bind").getAsString() : "U"),
					parseActivation(object.has("activation") ? object.get("activation").getAsString() : "PRESS"),
					parseContext(object.has("context") ? object.get("context").getAsString() : "IN_GAME")
				));
			}
		} finally {
			loading = false;
		}
	}

	@Override
	public Keybind register(String moduleId, String id, String name, Bind defaultBind) {
		return register(moduleId, id, name, defaultBind, Keybind.Activation.PRESS, Keybind.Context.IN_GAME);
	}

	@Override
	public Keybind register(String moduleId, String id, String name, Bind defaultBind, Keybind.Activation activation, Keybind.Context context) {
		String key = moduleId + ":" + id;
		KeybindImpl existing = binds.get(key);

		if (existing != null) {
			return existing;
		}

		StoredBind stored = storedBinds.get(key);
		KeybindImpl bind = new KeybindImpl(
			this,
			moduleId,
			id,
			name,
			defaultBind,
			stored == null ? defaultBind : stored.bind(),
			stored == null ? activation : stored.activation(),
			stored == null ? context : stored.context()
		);

		binds.put(key, bind);
		// Always register the vanilla mirror while options are still loading; its key is set below and
		// reconciled on the first tick.
		KeyMapping mapping = createMirror(bind);

		if (mapping != null) {
			bind.setMirror(mapping);
		}

		if (!loading) {
			saveLater();
		}

		return bind;
	}

	@Override
	public Optional<Keybind> find(String moduleId, String id) {
		KeybindImpl bind = binds.get(moduleId + ":" + id);
		return Optional.ofNullable(bind);
	}

	@Override
	public List<Keybind> all() {
		return new ArrayList<>(binds.values());
	}

	@Override
	public List<Keybind> forModule(String moduleId) {
		List<Keybind> list = new ArrayList<>();

		for (KeybindImpl bind : binds.values()) {
			if (bind.moduleId().equals(moduleId)) {
				list.add(bind);
			}
		}

		return list;
	}

	@Override
	public List<Keybind> conflictsOf(Keybind bind) {
		List<Keybind> list = new ArrayList<>();

		if (bind == null || !bind.isBound()) {
			return list;
		}

		for (KeybindImpl other : binds.values()) {
			if (other != bind && bind.bind().equals(other.bind())) {
				list.add(other);
			}
		}

		return list;
	}

	@Override
	public boolean hasConflict(Keybind bind) {
		return !conflictsOf(bind).isEmpty();
	}

	@Override
	public void save() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
			pendingSave = null;
		}

		Io.writeAsync(file, toJson());
	}

	void saveLater() {
		if (loading) {
			return;
		}

		if (pendingSave != null) {
			pendingSave.cancel(false);
		}

		pendingSave = Io.executor().schedule(this::save, 300L, TimeUnit.MILLISECONDS);
	}

	private JsonObject toJson() {
		JsonObject root = new JsonObject();
		root.addProperty("schema", 1);
		root.addProperty("mirror", mirrorInVanilla);
		JsonObject stored = new JsonObject();

		for (KeybindImpl bind : binds.values()) {
			JsonObject object = new JsonObject();
			object.addProperty("bind", bind.bind().serialized());
			object.addProperty("activation", bind.activation().name());
			object.addProperty("context", bind.context().name());
			object.addProperty("name", bind.name());
			stored.add(bind.moduleId() + ":" + bind.id(), object);
		}

		root.add("binds", stored);
		return root;
	}

	@Override
	public void reload() {
		load();

		for (KeybindImpl bind : binds.values()) {
			StoredBind stored = storedBinds.get(bind.moduleId() + ":" + bind.id());

			if (stored != null) {
				bind.setBind(stored.bind());
				bind.setActivation(stored.activation());
				bind.setContext(stored.context());
			}
		}

		markMirrorsChanged(syncAllMirrors(mirrorInVanilla));
	}

	@Override
	public String exportText() {
		return toJson().toString();
	}

	@Override
	public boolean importText(String text) {
		try {
			JsonElement element = com.google.gson.JsonParser.parseString(text);

			if (!element.isJsonObject()) {
				return false;
			}

			JsonObject root = element.getAsJsonObject();
			JsonObject stored = root.has("binds") && root.get("binds").isJsonObject() ? root.getAsJsonObject("binds") : new JsonObject();
			boolean applied = false;

			for (Map.Entry<String, JsonElement> entry : stored.entrySet()) {
				KeybindImpl bind = binds.get(entry.getKey());

				if (bind == null || !entry.getValue().isJsonObject()) {
					continue;
				}

				JsonObject object = entry.getValue().getAsJsonObject();

				if (object.has("bind")) {
					bind.setBind(Bind.parse(object.get("bind").getAsString()));
					applied = true;
				}

				if (object.has("activation")) {
					bind.setActivation(parseActivation(object.get("activation").getAsString()));
				}

				if (object.has("context")) {
					bind.setContext(parseContext(object.get("context").getAsString()));
				}
			}

			saveLater();
			return applied;
		} catch (RuntimeException exception) {
			LOGGER.warn("Invalid keybind export: {}", exception.getMessage());
			return false;
		}
	}

	@Override
	public boolean mirrorInVanilla() {
		return mirrorInVanilla;
	}

	@Override
	public void setMirrorInVanilla(boolean mirror) {
		this.mirrorInVanilla = mirror;
		saveLater();
		// Turning mirroring off unbinds the entries and stops syncing; turning it on pushes every bind again.
		markMirrorsChanged(syncAllMirrors(mirror));
	}

	@Override
	public int count() {
		return binds.size();
	}

	@Override
	@Nullable
	public Keybind capturing() {
		return capturing;
	}

	@Override
	public void setCapturing(@Nullable Keybind bind) {
		this.capturing = bind instanceof KeybindImpl impl ? impl : null;
	}

	/**
	 * @param moduleId a module id, or {@code null} for every bind
	 * @return a JSON snapshot of the matching binds, for profiles
	 */
	public JsonObject snapshotForProfile(@Nullable String moduleId) {
		JsonObject stored = new JsonObject();

		for (KeybindImpl bind : binds.values()) {
			if (moduleId != null && !bind.moduleId().equals(moduleId)) {
				continue;
			}

			JsonObject object = new JsonObject();
			object.addProperty("bind", bind.bind().serialized());
			object.addProperty("activation", bind.activation().name());
			object.addProperty("context", bind.context().name());
			stored.add(bind.moduleId() + ":" + bind.id(), object);
		}

		return stored;
	}

	/** Applies a keybind snapshot from a profile. Binds that are not registered are ignored. */
	public void applyProfile(JsonObject snapshot) {
		if (snapshot == null) {
			return;
		}

		boolean changed = false;

		for (Map.Entry<String, JsonElement> entry : snapshot.entrySet()) {
			KeybindImpl bind = binds.get(entry.getKey());

			if (bind == null || !entry.getValue().isJsonObject()) {
				continue;
			}

			JsonObject object = entry.getValue().getAsJsonObject();

			if (object.has("bind")) {
				bind.setBind(Bind.parse(object.get("bind").getAsString()));
				changed = true;
			}

			if (object.has("activation")) {
				try {
					bind.setActivation(Keybind.Activation.valueOf(object.get("activation").getAsString()));
					changed = true;
				} catch (IllegalArgumentException ignored) {
				}
			}

			if (object.has("context")) {
				try {
					bind.setContext(Keybind.Context.valueOf(object.get("context").getAsString()));
					changed = true;
				} catch (IllegalArgumentException ignored) {
				}
			}
		}

		if (changed) {
			save();
		}
	}

	/** Links a keybind to its config setting so both stay in sync. */
	public void attachConfig(String moduleId, String id, dev.core.impl.config.ConfigImpl config, String settingId) {
		KeybindImpl impl = binds.get(moduleId + ":" + id);

		if (impl != null) {
			impl.attachConfig(config, settingId);
		}
	}

	private static String mirrorName(KeybindImpl bind) {
		if ("corelib".equals(bind.moduleId()) && "open_menu".equals(bind.id())) {
			return "key.corelib.open_menu";
		}

		String base = bind.name() == null || bind.name().isBlank() ? "Core Lib Bind" : bind.name();

		if (KeyMapping.get(base) != null) {
			return base + " (" + bind.moduleId() + ":" + bind.id() + ")";
		}

		return base;
	}

	@Nullable
	private KeyMapping createMirror(KeybindImpl bind) {
		Bind def = bind.defaultBind();
		InputConstants.Type type = !def.isUnbound() && def.mouse() ? InputConstants.Type.MOUSE : InputConstants.Type.KEYSYM;
		int code = def.isUnbound() ? -1 : def.code();
		String name = mirrorName(bind);
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft != null && minecraft.options != null) {
			// Vanilla rejects new key mappings once options exist; skip before constructing one to avoid an orphan.
			LOGGER.warn("Keybind '{}' was registered after Minecraft started, so it has no Controls mirror; register it in the corelib entrypoint", name);
			return null;
		}

		try {
			// The constructor key becomes the vanilla Reset default; the current bind is applied right after.
			KeyMapping mapping = new KeyMapping(name, type, code, CATEGORY);
			KeyBindingHelper.registerKeyBinding(mapping);
			mirrors.add(mapping);
			InputConstants.Key wanted = mirrorInVanilla ? toInputKey(bind.bind()) : InputConstants.UNKNOWN;

			if (setMirrorKey(mapping, wanted)) {
				KeyMapping.resetMapping();
			}

			return mapping;
		} catch (Throwable throwable) {
			LOGGER.warn("Could not mirror the keybind '{}' into Minecraft Controls", name, throwable);
			return null;
		}
	}

	private static InputConstants.Key toInputKey(Bind bind) {
		if (bind == null || bind.isUnbound()) {
			return InputConstants.UNKNOWN;
		}

		return bind.mouse()
			? InputConstants.Type.MOUSE.getOrCreate(bind.code())
			: InputConstants.Type.KEYSYM.getOrCreate(bind.code());
	}

	private static boolean setMirrorKey(KeyMapping mapping, InputConstants.Key key) {
		try {
			if (key.equals(KeyBindingHelper.getBoundKeyOf(mapping))) {
				return false;
			}

			mapping.setKey(key);
			return true;
		} catch (Throwable throwable) {
			LOGGER.warn("Could not update the Controls mirror '{}'", mapping.getName(), throwable);
			return false;
		}
	}

	private boolean syncAllMirrors(boolean enabled) {
		boolean changed = false;

		for (KeybindImpl bind : binds.values()) {
			changed |= applyMirror(bind, enabled);
		}

		return changed;
	}

	/** Pushes one bind into its mirror, or makes the mirror Not Bound when mirroring is off. */
	private boolean applyMirror(KeybindImpl bind, boolean enabled) {
		KeyMapping mapping = bind.mirror();

		if (mapping == null) {
			return false;
		}

		return setMirrorKey(mapping, enabled ? toInputKey(bind.bind()) : InputConstants.UNKNOWN);
	}

	/** Called after a bind changes: pushes the new key into the vanilla Controls mirror. */
	void onBindChanged(KeybindImpl bind) {
		if (!mirrorInVanilla) {
			return;
		}

		if (applyMirror(bind, true)) {
			markMirrorsChanged(true);
		}
	}

	private void markMirrorsChanged(boolean changed) {
		if (!changed) {
			return;
		}

		// Rebuilds vanilla's key index so Controls conflict checks and click handling use the new keys.
		KeyMapping.resetMapping();
		vanillaOptionsDirty = true;
	}

	/** Saves vanilla options.txt once after mirror keys changed, so both files keep the same bind. */
	void flushVanillaOptions() {
		if (!vanillaOptionsDirty) {
			return;
		}

		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft == null || minecraft.options == null) {
			return;
		}

		vanillaOptionsDirty = false;
		Runnable save = () -> {
			Minecraft current = Minecraft.getInstance();

			if (current != null && current.options != null) {
				try {
					current.options.save();
				} catch (Throwable throwable) {
					LOGGER.warn("Could not save vanilla options for the mirrored keybinds: {}", throwable.getMessage());
				}
			}
		};

		if (minecraft.isSameThread()) {
			save.run();
		} else {
			minecraft.execute(save);
		}
	}

	/**
	 * Keeps Core Lib binds and their vanilla Controls mirrors in sync.
	 *
	 * <p>On the first tick, Core Lib pushes its saved binds into the mirrors, so an older options.txt does not
	 * overwrite a key saved in Core Lib. After that, rebinds, Resets and clears made in vanilla Controls are pulled
	 * back into Core Lib.
	 */
	void syncFromMirrors() {
		if (!mirrorSyncStarted) {
			mirrorSyncStarted = true;
			markMirrorsChanged(syncAllMirrors(mirrorInVanilla));
			return;
		}

		if (!mirrorInVanilla) {
			return;
		}

		for (KeybindImpl bind : binds.values()) {
			KeyMapping mapping = bind.mirror();

			if (mapping == null) {
				continue;
			}

			try {
				InputConstants.Key key = KeyBindingHelper.getBoundKeyOf(mapping);
				int value = key.getValue();

				if (value < 0) {
					if (bind.isBound()) {
						bind.setBind(Bind.UNBOUND);
					}

					continue;
				}

				boolean mouse = key.getType() == InputConstants.Type.MOUSE;
				Bind current = bind.bind();

				if (current.mouse() != mouse || current.code() != value) {
					// Minecraft Controls stores one key, not modifier combos, so a change there drops the modifiers.
					bind.setBind(mouse ? Bind.mouse(value, 0) : Bind.key(value));
				}
			} catch (Throwable throwable) {
				// A mapping removed by another mod is not fatal.
			}
		}
	}

	/** @return true when the bind's key is also assigned to a key that is not a Core Lib mirror */
	public boolean hasVanillaConflict(Keybind bind) {
		if (!(bind instanceof KeybindImpl impl) || !impl.isBound()) {
			return false;
		}

		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft == null || minecraft.options == null) {
			return false;
		}

		InputConstants.Key target = toInputKey(impl.bind());
		KeyMapping own = impl.mirror();

		for (KeyMapping mapping : minecraft.options.keyMappings) {
			if (mapping == null || mapping == own || mirrors.contains(mapping)) {
				continue;
			}

			try {
				if (mapping.isUnbound()) {
					continue;
				}

				if (target.equals(KeyBindingHelper.getBoundKeyOf(mapping))) {
					return true;
				}
			} catch (Throwable throwable) {
				// Ignore mappings that cannot be read.
			}
		}

		return false;
	}

	private static Keybind.Activation parseActivation(String value) {
		try {
			return Keybind.Activation.valueOf(value);
		} catch (RuntimeException exception) {
			return Keybind.Activation.PRESS;
		}
	}

	private static Keybind.Context parseContext(String value) {
		try {
			return Keybind.Context.valueOf(value);
		} catch (RuntimeException exception) {
			return Keybind.Context.IN_GAME;
		}
	}

	private record StoredBind(Bind bind, Keybind.Activation activation, Keybind.Context context) {
	}
}
