package dev.core.api.config;

import java.util.List;

import java.util.Map;

import org.jetbrains.annotations.Nullable;

/**
 * Keeps one config per module and owns file persistence.
 */
public interface ConfigRegistry {
	/**
	 * Creates and loads a config. Called by {@link ConfigBuilder#build()}.
	 *
	 * @param builder the declaration
	 * @return the live config
	 */
	Config create(ConfigBuilder builder);

	/** @return the config of a module, or {@code null} */
	@Nullable
	Config get(String moduleId);

	/** @return every config */
	List<Config> all();

	/** Saves every config now. */
	void saveAll();

	/** Resets every editable setting of every module. */
	void resetAll();

	/**
	 * Registers a migration hook. Core Lib calls it when a config file has an
	 * older schema version than the builder declared.
	 *
	 * @param moduleId the module id
	 * @param migration the hook; edit the values map in place
	 */
	void registerMigration(String moduleId, Migration migration);

	/** Called every second on the client thread to pick up manual file edits. */
	void pollFileChanges();

	/** @return a JSON object with every module config, for the export button */
	String exportAll();

	/** @return the number of registered configs */
	int count();

	/** A schema migration hook. */
	@FunctionalInterface
	interface Migration {
		/**
		 * @param fromVersion the version stored in the file
		 * @param toVersion   the current version
		 * @param values      the stored values; change them in place
		 */
		void migrate(int fromVersion, int toVersion, Map<String, Object> values);
	}
}
