package dev.core.api.profile;

import java.util.List;

import org.jetbrains.annotations.Nullable;

/**
 * Named profiles.
 *
 * <p>A global profile captures the enabled state and every setting of every
 * module, for example "PvP", "Clean" or "Screenshots". A module profile stores
 * only the settings of one module.
 */
public interface Profiles {
	/**
	 * One saved profile.
	 *
	 * @param name      the profile name
	 * @param global    true for a global profile
	 * @param createdAt epoch millis
	 */
	record Profile(String name, boolean global, long createdAt) {
	}

	/** @return every global profile, newest first */
	List<Profile> global();

	/**
	 * Saves the current state of every module as a global profile.
	 *
	 * @param name the profile name
	 * @return the profile
	 */
	Profile saveGlobal(String name);

	/**
	 * Applies a global profile.
	 *
	 * @param name the name
	 * @return true when found
	 */
	boolean applyGlobal(String name);

	/** Deletes a global profile. */
	boolean deleteGlobal(String name);

	/** Renames a global profile. */
	boolean renameGlobal(String oldName, String newName);

	/** @return a shareable export string */
	@Nullable
	String exportGlobal(String name);

	/**
	 * Imports a global profile from {@link #exportGlobal(String)} text (a
	 * {@code CORE1:} string, line breaks allowed) or from raw profile JSON with a
	 * {@code modules} object. The profile is validated and saved before this
	 * method returns, so it can be applied right away.
	 *
	 * @param text the text
	 * @return the imported profile, or {@code null}
	 */
	@Nullable
	Profile importText(String text);

	/** @return the last applied global profile, or {@code null} */
	@Nullable
	Profile current();

	/**
	 * Applies the next global profile in name order.
	 *
	 * @return the applied profile, or {@code null} when there are none
	 */
	@Nullable
	Profile cycle();

	/** @return module profiles */
	List<Profile> module(String moduleId);

	/** Saves a module profile. */
	Profile saveModule(String moduleId, String name);

	/** Applies a module profile. */
	boolean applyModule(String moduleId, String name);

	/** Deletes a module profile. */
	boolean deleteModule(String moduleId, String name);

	/** @return the number of global profiles */
	int globalCount();
}
