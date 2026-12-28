package dev.core.api.module;

import org.jetbrains.annotations.Nullable;

/**
 * The live state of a module as shown by its card.
 *
 * @param enabled      true when the module is on
 * @param reloadPending true after a toggle of a module that requires a resource reload
 * @param error        the crash message, or {@code null}
 * @param lastUsedAt   epoch millis of the last toggle or settings visit
 */
public record ModuleStatus(boolean enabled, boolean reloadPending, @Nullable String error, long lastUsedAt) {
	/** @return true when the module crashed and was auto-disabled */
	public boolean hasError() {
		return error != null && !error.isBlank();
	}

	/** @return the highest priority badge text */
	public String badge() {
		if (hasError()) {
			return "Error";
		}

		if (reloadPending) {
			return "Reload needed";
		}

		return enabled ? "Enabled" : "Disabled";
	}
}
