package dev.core.api.event;

import dev.core.api.social.Social;

/**
 * The shared event bus of Core Lib.
 *
 * <p>Modules register listeners once, for example:
 * <pre>{@code
 * CoreLib.events().moduleToggled().register((module, enabled) -> ...);
 * }</pre>
 */
public final class Events {
	private final CoreEvent<ModuleToggledEvent> moduleToggled = CoreEvent.create(
		ModuleToggledEvent.class,
		listeners -> (module, enabled) -> {
			for (ModuleToggledEvent listener : listeners) {
				listener.onToggled(module, enabled);
			}
		}
	);

	private final CoreEvent<SocialChangedEvent> socialChanged = CoreEvent.create(
		SocialChangedEvent.class,
		listeners -> (entry, removed) -> {
			for (SocialChangedEvent listener : listeners) {
				listener.onChanged(entry, removed);
			}
		}
	);

	private final CoreEvent<ProfileAppliedEvent> profileApplied = CoreEvent.create(
		ProfileAppliedEvent.class,
		listeners -> (profile, global) -> {
			for (ProfileAppliedEvent listener : listeners) {
				listener.onApplied(profile, global);
			}
		}
	);

	/** Creates an empty event bus. Internal API. */
	public Events() {
	}

	/** @return the event fired when a module changes state */
	public CoreEvent<ModuleToggledEvent> moduleToggled() {
		return moduleToggled;
	}

	/** @return the event fired when a social entry changes */
	public CoreEvent<SocialChangedEvent> socialChanged() {
		return socialChanged;
	}

	/** @return the event fired when a profile is applied */
	public CoreEvent<ProfileAppliedEvent> profileApplied() {
		return profileApplied;
	}

	/** @return the total number of registered event listeners */
	public int listenerCount() {
		return moduleToggled.listenerCount() + socialChanged.listenerCount() + profileApplied.listenerCount();
	}

	/** Internal helper for the social implementation. */
	public void fireSocialChanged(Social.Entry entry, boolean removed) {
		socialChanged.invoker().onChanged(entry, removed);
	}
}
