package dev.core.api.event;

import dev.core.api.module.Module;

/**
 * Fired when a module is enabled or disabled, including auto-disable after a
 * crash.
 */
@FunctionalInterface
public interface ModuleToggledEvent {
	/**
	 * @param module  the module
	 * @param enabled the new state
	 */
	void onToggled(Module module, boolean enabled);
}
