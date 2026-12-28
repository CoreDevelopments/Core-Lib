package dev.core.impl.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;

import dev.core.api.config.Config;
import dev.core.api.config.ConfigBuilder;
import dev.core.api.config.ConfigRegistry;
import dev.core.api.config.SettingType;
import dev.core.impl.keybind.KeybindManagerImpl;
import dev.core.impl.util.Io;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Creates configs, debounces saves and watches files for manual edits. */
public final class ConfigRegistryImpl implements ConfigRegistry {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/Config");
	private static final long DEBOUNCE_MS = 400L;

	private final Map<String, ConfigImpl> configs = new LinkedHashMap<>();
	private final Map<String, Migration> migrations = new ConcurrentHashMap<>();
	private final Map<String, ScheduledFuture<?>> pendingSaves = new ConcurrentHashMap<>();
	private final KeybindManagerImpl keybinds;

	public ConfigRegistryImpl(KeybindManagerImpl keybinds) {
		this.keybinds = keybinds;
		Io.ensureDir(Io.baseDir());
	}

	@Override
	public Config create(ConfigBuilder builder) {
		String moduleId = builder.moduleId();

		if (configs.containsKey(moduleId)) {
			return configs.get(moduleId);
		}

		Path file = Io.baseDir().resolve(moduleId + ".json");
		ConfigImpl config = new ConfigImpl(moduleId, builder.schemaVersion(), builder.specs(), this, file);
		config.loadInitial();

		for (var setting : config.settingsImpl()) {
			if (setting.type() == SettingType.KEYBIND) {
				var bind = keybinds.register(
					moduleId,
					setting.id(),
					setting.label(),
					setting.spec().defaultBind(),
					setting.spec().activation(),
					setting.spec().context()
				);
				keybinds.attachConfig(moduleId, setting.id(), config, setting.id());
				config.applyBind(setting.id(), bind.bind());
			}
		}

		configs.put(moduleId, config);
		return config;
	}

	@Override
	@Nullable
	public Config get(String moduleId) {
		return configs.get(moduleId);
	}

	@Override
	public List<Config> all() {
		return new ArrayList<>(configs.values());
	}

	@Override
	public void saveAll() {
		for (ConfigImpl config : configs.values()) {
			config.saveNow();
		}
	}

	@Override
	public void resetAll() {
		for (ConfigImpl config : configs.values()) {
			config.resetAll();
		}
	}

	@Override
	public void registerMigration(String moduleId, Migration migration) {
		if (migration != null) {
			migrations.put(moduleId, migration);
		}
	}

	@Nullable
	Migration migration(String moduleId) {
		return migrations.get(moduleId);
	}

	void scheduleSave(ConfigImpl config) {
		ScheduledFuture<?> previous = pendingSaves.remove(config.moduleId());

		if (previous != null) {
			previous.cancel(false);
		}

		ScheduledFuture<?> future = Io.executor().schedule(() -> {
			pendingSaves.remove(config.moduleId());
			Io.writeNow(config.file(), Io.gson().toJson(config.toJson()));
		}, DEBOUNCE_MS, TimeUnit.MILLISECONDS);

		pendingSaves.put(config.moduleId(), future);
	}

	@Override
	public void pollFileChanges() {
		Minecraft minecraft = Minecraft.getInstance();

		for (ConfigImpl config : List.copyOf(configs.values())) {
			long modified = Io.modifiedAt(config.file());

			if (modified <= config.loadedAt() || modified <= config.lastSaveAt() + 1500L) {
				continue;
			}

			config.markLoaded();
			Io.executor().execute(() -> {
				JsonObject json = Io.readObject(config.file());

				if (json == null) {
					return;
				}

				minecraft.execute(() -> {
					config.applyJson(json, false, false);
					LOGGER.info("Reloaded {} from disk", config.file().getFileName());
				});
			});
		}
	}

	@Override
	public String exportAll() {
		JsonObject root = new JsonObject();
		root.addProperty("schema", 1);
		root.addProperty("type", "corelib-configs");

		for (ConfigImpl config : configs.values()) {
			root.add(config.moduleId(), config.toJson());
		}

		return root.toString();
	}

	/** @return a map of module id to its snapshot, for global profiles */
	public Map<String, Map<String, Object>> snapshotAll() {
		Map<String, Map<String, Object>> map = new LinkedHashMap<>();

		for (ConfigImpl config : configs.values()) {
			map.put(config.moduleId(), config.snapshot());
		}

		return map;
	}

	/** Applies a module snapshot. */
	public void applySnapshot(String moduleId, Map<String, Object> values) {
		ConfigImpl config = configs.get(moduleId);

		if (config != null) {
			config.apply(values);
		}
	}

	/** @return the number of configs */
	@Override
	public int count() {
		return configs.size();
	}
}
