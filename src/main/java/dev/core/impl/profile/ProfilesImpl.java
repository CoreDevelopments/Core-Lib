package dev.core.impl.profile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.core.api.CoreLib;
import dev.core.api.config.Config;
import dev.core.api.config.SettingSpec;
import dev.core.api.config.SettingType;
import dev.core.api.notify.NotificationType;
import dev.core.api.profile.Profiles;
import dev.core.impl.config.ConfigImpl;
import dev.core.impl.config.ConfigRegistryImpl;
import dev.core.impl.module.ModuleRegistryImpl;
import dev.core.impl.util.Io;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Global and per-module profiles, stored as JSON and shareable as text. */
public final class ProfilesImpl implements Profiles {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/Profiles");
	private static final String EXPORT_PREFIX = "CORE1:";

	private final ConfigRegistryImpl configs;
	private final ModuleRegistryImpl modules;
	private final dev.core.impl.keybind.KeybindManagerImpl keybinds;
	private final Path dir = Io.profileDir();
	private final Path moduleDir = Io.profileDir().resolve("module");
	private @Nullable Profile current;

	public ProfilesImpl(ConfigRegistryImpl configs, ModuleRegistryImpl modules, dev.core.impl.keybind.KeybindManagerImpl keybinds) {
		this.configs = configs;
		this.modules = modules;
		this.keybinds = keybinds;
		Io.ensureDir(dir);
		Io.ensureDir(moduleDir);
	}

	// ------------------------------------------------------------------
	// Global profiles
	// ------------------------------------------------------------------

	@Override
	public List<Profile> global() {
		List<Profile> list = new ArrayList<>();
		Io.ensureDir(dir);

		try (Stream<Path> files = Files.list(dir)) {
			files.filter(Files::isRegularFile).filter(path -> path.getFileName().toString().endsWith(".json")).forEach(path -> {
				JsonObject json = Io.readObject(path);

				if (json == null) {
					return;
				}

				list.add(new Profile(
					json.has("name") ? json.get("name").getAsString() : stripExtension(path.getFileName().toString()),
					true,
					json.has("created_at") ? json.get("created_at").getAsLong() : Io.modifiedAt(path)
				));
			});
		} catch (IOException exception) {
			LOGGER.warn("Could not list profiles: {}", exception.getMessage());
		}

		list.sort(Comparator.comparingLong(Profile::createdAt).reversed());
		return list;
	}

	@Override
	public Profile saveGlobal(String name) {
		String safeName = requireName(name);
		long now = System.currentTimeMillis();
		JsonObject root = new JsonObject();
		root.addProperty("schema", 1);
		root.addProperty("name", safeName);
		root.addProperty("created_at", now);
		Map<String, Boolean> enabled = modules.snapshotEnabled();
		JsonObject moduleObject = new JsonObject();

		for (String moduleId : modules.ids()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("enabled", enabled.getOrDefault(moduleId, false));
			Config config = configs.get(moduleId);

			if (config != null) {
				try {
					JsonObject snapshot = JsonParser.parseString(config.exportJson()).getAsJsonObject();

					if (snapshot.has("values") && snapshot.get("values").isJsonObject()) {
						JsonObject savedValues = snapshot.getAsJsonObject("values");
						JsonObject savedMeta = snapshot.has("meta") && snapshot.get("meta").isJsonObject() ? snapshot.getAsJsonObject("meta") : null;
						entry.add("values", savedValues);
						// Explicit colour meta (Static when missing) lets Apply restore the exact saved look.
						entry.add("meta", completeMeta(config, savedValues, savedMeta));
					}

					// Store the config schema so older profiles run config migrations on Apply.
					entry.addProperty("schema", snapshot.has("schema") && snapshot.get("schema").isJsonPrimitive() ? snapshot.get("schema").getAsInt() : config.schemaVersion());
				} catch (RuntimeException exception) {
					LOGGER.warn("Could not snapshot config {}: {}", moduleId, exception.getMessage());
				}
			}

			moduleObject.add(moduleId, entry);
		}

		root.add("modules", moduleObject);
		// Standalone binds (menu key, module toggle binds, ...) travel with the profile.
		// Keybinds declared as config settings are already inside each module's values.
		root.add("keybinds", keybinds.snapshotForProfile(null));
		// Write before returning so Export or Apply can read the file right away.
		writeNow(fileFor(safeName), root);
		return new Profile(safeName, true, now);
	}

	@Override
	public boolean applyGlobal(String name) {
		Path file = findFile(name);
		JsonObject root = file == null ? null : Io.readObject(file);

		if (root == null) {
			return false;
		}

		JsonObject moduleObject = root.has("modules") && root.get("modules").isJsonObject() ? root.getAsJsonObject("modules") : new JsonObject();
		Map<String, Boolean> states = new LinkedHashMap<>();

		for (Map.Entry<String, JsonElement> entry : moduleObject.entrySet()) {
			String moduleId = entry.getKey();

			if (!modules.isRegistered(moduleId) || !entry.getValue().isJsonObject()) {
				continue;
			}

			JsonObject object = entry.getValue().getAsJsonObject();
			states.put(moduleId, object.has("enabled") && object.get("enabled").getAsBoolean());
			ConfigImpl config = (ConfigImpl) configs.get(moduleId);
			boolean hasValues = object.has("values") && object.get("values").isJsonObject();
			boolean hasMeta = object.has("meta") && object.get("meta").isJsonObject();

			if (config != null && (hasValues || hasMeta)) {
				JsonObject applyRoot = new JsonObject();
				// Old profiles without a schema are applied as the current schema.
				int schema = object.has("schema") && object.get("schema").isJsonPrimitive() ? object.get("schema").getAsInt() : config.schemaVersion();
				applyRoot.addProperty("schema", schema);
				JsonObject savedMeta = hasMeta ? object.getAsJsonObject("meta") : null;

				if (hasValues) {
					JsonObject savedValues = object.getAsJsonObject("values");
					applyRoot.add("values", savedValues);
					// Colours present in the profile without meta return to Static, matching the saved look.
					JsonObject meta = completeMeta(config, savedValues, savedMeta);

					if (meta.size() > 0) {
						applyRoot.add("meta", meta);
					}
				} else {
					applyRoot.add("meta", savedMeta);
				}

				// Merge so values missing from an older profile stay as they are.
				config.importJson(applyRoot.toString(), true);
			}
		}

		if (root.has("keybinds") && root.get("keybinds").isJsonObject()) {
			keybinds.applyProfile(root.getAsJsonObject("keybinds"));
		}

		modules.applyProfileStates(states);
		modules.saveNow();
		Profile profile = new Profile(root.has("name") ? root.get("name").getAsString() : name, true, root.has("created_at") ? root.get("created_at").getAsLong() : 0L);
		current = profile;
		CoreLib.events().profileApplied().invoker().onApplied(profile, true);
		CoreLib.notify(NotificationType.SUCCESS, "Profile loaded", "Applied '" + profile.name() + "' to all modules");
		return true;
	}

	@Override
	public boolean deleteGlobal(String name) {
		Path file = findFile(name);

		if (file == null) {
			return false;
		}

		try {
			Files.deleteIfExists(file);

			if (current != null && current.name().equalsIgnoreCase(name)) {
				current = null;
			}

			return true;
		} catch (IOException exception) {
			LOGGER.warn("Could not delete profile {}: {}", name, exception.getMessage());
			return false;
		}
	}

	@Override
	public boolean renameGlobal(String oldName, String newName) {
		Path file = findFile(oldName);
		JsonObject root = file == null ? null : Io.readObject(file);

		if (root == null || newName == null || newName.isBlank()) {
			return false;
		}

		String safeNew = newName.trim();
		root.addProperty("name", safeNew);
		Path target = fileFor(safeNew);
		writeNow(target, root);

		try {
			// Names with different unsafe characters can share one file name; never delete the new file.
			if (!target.toAbsolutePath().normalize().equals(file.toAbsolutePath().normalize())) {
				Files.deleteIfExists(file);
			}
		} catch (IOException exception) {
			LOGGER.warn("Could not delete old profile file: {}", exception.getMessage());
		}

		if (current != null && current.name().equalsIgnoreCase(oldName)) {
			current = new Profile(safeNew, true, current.createdAt());
		}

		return true;
	}

	@Override
	@Nullable
	public String exportGlobal(String name) {
		Path file = findFile(name);
		JsonObject root = file == null ? null : Io.readObject(file);

		if (root == null) {
			return null;
		}

		byte[] bytes = Io.gson().toJson(root).getBytes(StandardCharsets.UTF_8);
		return EXPORT_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	@Override
	@Nullable
	public Profile importText(String text) {
		if (text == null) {
			return null;
		}

		String trimmed = text.trim();

		if (trimmed.isEmpty()) {
			return null;
		}

		try {
			JsonObject root;

			if (trimmed.startsWith(EXPORT_PREFIX)) {
				// Clipboard text may arrive with line breaks; Base64 ignores white space.
				String payload = trimmed.substring(EXPORT_PREFIX.length()).replaceAll("\\s+", "");
				byte[] bytes = Base64.getUrlDecoder().decode(payload);
				JsonElement element = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));

				if (!element.isJsonObject()) {
					return null;
				}

				root = element.getAsJsonObject();
			} else if (trimmed.startsWith("{")) {
				JsonElement element = JsonParser.parseString(trimmed);

				if (!element.isJsonObject()) {
					return null;
				}

				root = element.getAsJsonObject();
			} else {
				return null;
			}

			if (!root.has("modules") || !root.get("modules").isJsonObject()) {
				LOGGER.warn("Invalid profile import: missing modules object");
				return null;
			}

			String name = root.has("name") && root.get("name").isJsonPrimitive() ? root.get("name").getAsString() : "Imported";

			if (name == null || name.isBlank()) {
				name = "Imported";
			}

			String unique = uniqueName(name.trim());
			long now = System.currentTimeMillis();
			root.addProperty("name", unique);
			root.addProperty("created_at", now);
			writeNow(fileFor(unique), root);
			return new Profile(unique, true, now);
		} catch (RuntimeException exception) {
			LOGGER.warn("Invalid profile import: {}", exception.getMessage());
			return null;
		}
	}

	@Override
	@Nullable
	public Profile current() {
		return current;
	}

	@Override
	@Nullable
	public Profile cycle() {
		List<Profile> all = new ArrayList<>(global());

		if (all.isEmpty()) {
			return null;
		}

		all.sort(Comparator.comparing(Profile::name, String.CASE_INSENSITIVE_ORDER));
		int index = 0;

		if (current != null) {
			for (int i = 0; i < all.size(); i++) {
				if (all.get(i).name().equalsIgnoreCase(current.name())) {
					index = (i + 1) % all.size();
					break;
				}
			}
		}

		Profile next = all.get(index);
		return applyGlobal(next.name()) ? next : null;
	}

	// ------------------------------------------------------------------
	// Module profiles
	// ------------------------------------------------------------------

	@Override
	public List<Profile> module(String moduleId) {
		List<Profile> list = new ArrayList<>();
		Path directory = moduleDir.resolve(moduleId);
		Io.ensureDir(directory);

		try (Stream<Path> files = Files.list(directory)) {
			files.filter(Files::isRegularFile).filter(path -> path.getFileName().toString().endsWith(".json")).forEach(path -> {
				JsonObject json = Io.readObject(path);

				if (json == null) {
					return;
				}

				list.add(new Profile(
					json.has("name") ? json.get("name").getAsString() : stripExtension(path.getFileName().toString()),
					false,
					json.has("created_at") ? json.get("created_at").getAsLong() : Io.modifiedAt(path)
				));
			});
		} catch (IOException exception) {
			LOGGER.warn("Could not list module profiles: {}", exception.getMessage());
		}

		list.sort(Comparator.comparing(Profile::name, String.CASE_INSENSITIVE_ORDER));
		return list;
	}

	@Override
	public Profile saveModule(String moduleId, String name) {
		String safeName = requireName(name);
		long now = System.currentTimeMillis();
		Config config = configs.get(moduleId);
		JsonObject root = new JsonObject();
		root.addProperty("schema", 1);
		root.addProperty("name", safeName);
		root.addProperty("created_at", now);
		JsonObject values = new JsonObject();
		JsonObject meta = null;

		if (config != null) {
			try {
				JsonObject snapshot = JsonParser.parseString(config.exportJson()).getAsJsonObject();

				if (snapshot.has("values") && snapshot.get("values").isJsonObject()) {
					values = snapshot.getAsJsonObject("values");
				}

				JsonObject savedMeta = snapshot.has("meta") && snapshot.get("meta").isJsonObject() ? snapshot.getAsJsonObject("meta") : null;
				// Explicit colour meta (Static when missing) lets Apply restore the exact saved look.
				meta = completeMeta(config, values, savedMeta);
				// Store the config schema so older profiles run config migrations on Apply.
				root.addProperty("config_schema", snapshot.has("schema") && snapshot.get("schema").isJsonPrimitive() ? snapshot.get("schema").getAsInt() : config.schemaVersion());
			} catch (RuntimeException exception) {
				LOGGER.warn("Could not snapshot config {}: {}", moduleId, exception.getMessage());
			}
		}

		root.add("values", values);

		if (meta != null && meta.size() > 0) {
			root.add("meta", meta);
		}

		root.add("keybinds", keybinds.snapshotForProfile(moduleId));
		Path directory = moduleDir.resolve(moduleId);
		Io.ensureDir(directory);
		writeNow(directory.resolve(Io.safeFileName(safeName) + ".json"), root);
		return new Profile(safeName, false, now);
	}

	@Override
	public boolean applyModule(String moduleId, String name) {
		Path directory = moduleDir.resolve(moduleId);
		Path file = findIn(directory, name);
		JsonObject root = file == null ? null : Io.readObject(file);
		ConfigImpl config = (ConfigImpl) configs.get(moduleId);

		if (root == null || config == null) {
			return false;
		}

		boolean hasValues = root.has("values") && root.get("values").isJsonObject();
		boolean hasMeta = root.has("meta") && root.get("meta").isJsonObject();

		if (hasValues || hasMeta) {
			JsonObject applyRoot = new JsonObject();
			// Old module profiles without config_schema are applied as the current schema.
			int schema = root.has("config_schema") && root.get("config_schema").isJsonPrimitive() ? root.get("config_schema").getAsInt() : config.schemaVersion();
			applyRoot.addProperty("schema", schema);
			JsonObject savedMeta = hasMeta ? root.getAsJsonObject("meta") : null;

			if (hasValues) {
				JsonObject savedValues = root.getAsJsonObject("values");
				applyRoot.add("values", savedValues);
				// Colours present in the profile without meta return to Static, matching the saved look.
				JsonObject meta = completeMeta(config, savedValues, savedMeta);

				if (meta.size() > 0) {
					applyRoot.add("meta", meta);
				}
			} else {
				applyRoot.add("meta", savedMeta);
			}

			config.importJson(applyRoot.toString(), true);
		}

		if (root.has("keybinds") && root.get("keybinds").isJsonObject()) {
			keybinds.applyProfile(root.getAsJsonObject("keybinds"));
		}

		Profile profile = new Profile(name, false, 0L);
		CoreLib.events().profileApplied().invoker().onApplied(profile, false);
		CoreLib.notify(NotificationType.SUCCESS, "Profile loaded", "Applied '" + name + "' to " + moduleId);
		return true;
	}

	@Override
	public boolean deleteModule(String moduleId, String name) {
		Path file = findIn(moduleDir.resolve(moduleId), name);

		if (file == null) {
			return false;
		}

		try {
			Files.deleteIfExists(file);
			return true;
		} catch (IOException exception) {
			LOGGER.warn("Could not delete module profile: {}", exception.getMessage());
			return false;
		}
	}

	@Override
	public int globalCount() {
		return global().size();
	}

	// ------------------------------------------------------------------
	// Helpers
	// ------------------------------------------------------------------

	/** Writes a small profile file now, so Apply and Export see it directly after Save or Import. */
	private void writeNow(Path file, JsonObject root) {
		Io.writeNow(file, Io.gson().toJson(root));
	}

	/**
	 * Returns colour meta for every colour setting present in the values, adding
	 * Static entries for colours that have no meta yet. Applying a profile then
	 * restores the exact saved animation state instead of keeping a live one.
	 */
	private static JsonObject completeMeta(Config config, JsonObject values, @Nullable JsonObject savedMeta) {
		JsonObject meta = savedMeta == null ? new JsonObject() : savedMeta.deepCopy();

		for (SettingSpec<?> spec : config.rows()) {
			if (spec.type() != SettingType.COLOR || !values.has(spec.id())) {
				continue;
			}

			JsonElement existing = meta.get(spec.id());

			if (existing != null && existing.isJsonObject()) {
				continue;
			}

			JsonElement value = values.get(spec.id());

			if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
				continue;
			}

			JsonObject color = new JsonObject();
			color.addProperty("animation", Config.Animation.STATIC.name());
			color.addProperty("secondary", value.getAsInt());
			meta.add(spec.id(), color);
		}

		return meta;
	}

	private static String requireName(String name) {
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("Profile name must not be blank");
		}

		return name.trim();
	}

	private Path fileFor(String name) {
		Io.ensureDir(dir);
		return dir.resolve(Io.safeFileName(name) + ".json");
	}

	@Nullable
	private Path findFile(String name) {
		if (name == null) {
			return null;
		}

		return findIn(dir, name);
	}

	@Nullable
	private static Path findIn(Path directory, String name) {
		if (!Files.isDirectory(directory)) {
			return null;
		}

		Path direct = directory.resolve(Io.safeFileName(name) + ".json");

		if (Files.isRegularFile(direct)) {
			return direct;
		}

		try (Stream<Path> files = Files.list(directory)) {
			return files.filter(Files::isRegularFile).filter(path -> {
				JsonObject json = Io.readObject(path);
				String stored = json != null && json.has("name") ? json.get("name").getAsString() : stripExtension(path.getFileName().toString());
				return stored.equalsIgnoreCase(name);
			}).findFirst().orElse(null);
		} catch (IOException exception) {
			return null;
		}
	}

	private String uniqueName(String name) {
		List<Profile> existing = global();
		String candidate = name;
		int suffix = 2;

		while (containsName(existing, candidate)) {
			candidate = name + " (" + suffix + ")";
			suffix++;
		}

		return candidate;
	}

	private static boolean containsName(List<Profile> profiles, String name) {
		for (Profile profile : profiles) {
			if (profile.name().equalsIgnoreCase(name)) {
				return true;
			}
		}

		return false;
	}

	private static String stripExtension(String fileName) {
		int dot = fileName.lastIndexOf('.');
		return dot > 0 ? fileName.substring(0, dot) : fileName;
	}
}
