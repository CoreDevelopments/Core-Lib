package dev.core.api.module;

import java.util.List;
import java.util.Optional;

import dev.core.api.config.Config;
import org.jetbrains.annotations.Nullable;

/**
 * The registry of all modules. Core Lib passes it to every {@code corelib}
 * entrypoint.
 */
public interface ModuleRegistry {
	/**
	 * Registers a module. Registration is idempotent by id: a second module with
	 * the same id is rejected and logged.
	 *
	 * @param module the module
	 */
	void register(Module module);

	/** @return true when a module with this id exists */
	boolean isRegistered(String id);

	/** @return the module, if present */
	Optional<Module> find(String id);

	/**
	 * @param id the module id
	 * @return the module
	 * @throws IllegalArgumentException when the module is not registered
	 */
	Module get(String id);

	/** @return all modules in registration order */
	List<Module> all();

	/** @return modules in a category */
	List<Module> byCategory(ModuleCategory category);

	/**
	 * @param moduleId the module id
	 * @return the Fabric mod id that registered the module through the
	 *         {@code corelib} entrypoint, or {@code null} when the module was
	 *         registered from code with {@code CoreLib.register(...)}
	 */
	@Nullable
	String owner(String moduleId);

	/**
	 * Enables or disables a module immediately and persists the state.
	 *
	 * @param id      the module id
	 * @param enabled the new state
	 * @return true when the state changed
	 */
	boolean setEnabled(String id, boolean enabled);

	/**
	 * Flips a module.
	 *
	 * @param id the module id
	 * @return true when the module is now enabled
	 */
	boolean toggle(String id);

	/**
	 * Fast state read. No allocation.
	 *
	 * @param id the module id
	 * @return true when the module is enabled and has no error
	 */
	boolean isEnabled(String id);

	/** @return the full state of a module */
	ModuleStatus status(String id);

	/** @return the config of a module, or {@code null} when it has none */
	@Nullable
	Config config(String id);

	/** @return the time the module took to register, in microseconds */
	long loadTimeMicros(String id);

	/** Marks the module as no longer needing a resource reload. */
	void clearReloadPending(String id);

	/** @return the number of registered modules */
	int count();

	/** @return true when a module that crashes in a callback is disabled automatically */
	boolean autoDisableOnCrash();

	/** Turns crash auto-disable on or off. */
	void setAutoDisableOnCrash(boolean enabled);

	/** Saves the enabled states to disk now. */
	void save();
}
