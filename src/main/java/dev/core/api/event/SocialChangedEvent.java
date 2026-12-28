package dev.core.api.event;

import dev.core.api.social.Social;

/**
 * Fired after a social entry was added, changed or removed.
 */
@FunctionalInterface
public interface SocialChangedEvent {
	/**
	 * @param entry   the entry; for a removal it is the entry that was removed
	 * @param removed true when the entry was removed
	 */
	void onChanged(Social.Entry entry, boolean removed);
}
