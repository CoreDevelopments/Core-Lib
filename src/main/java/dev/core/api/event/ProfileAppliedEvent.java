package dev.core.api.event;

import dev.core.api.profile.Profiles;

/**
 * Fired after a profile was applied.
 */
@FunctionalInterface
public interface ProfileAppliedEvent {
	/**
	 * @param profile the applied profile
	 * @param global  true for a global profile, false for a module profile
	 */
	void onApplied(Profiles.Profile profile, boolean global);
}
