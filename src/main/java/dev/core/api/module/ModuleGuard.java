package dev.core.api.module;

import dev.core.api.CoreLib;

/**
 * Helpers for mixins.
 *
 * <p>The cheapest guard is a direct read:
 * <pre>{@code
 * if (!CoreLib.isEnabled("my_feature")) {
 *     return;
 * }
 * }</pre>
 *
 * <p>For an inject at the head of a method:
 * <pre>{@code
 * @Inject(method = "render", at = @At("HEAD"), cancellable = true)
 * private void corelib$skipWhenOff(CallbackInfo ci) {
 *     if (ModuleGuard.off("my_feature")) {
 *         ci.cancel();
 *     }
 * }
 * }</pre>
 */
public final class ModuleGuard {
	private ModuleGuard() {
	}

	/**
	 * @param moduleId the module id
	 * @return true when the module is off
	 */
	public static boolean off(String moduleId) {
		return !CoreLib.isEnabled(moduleId);
	}

	/**
	 * @param moduleId the module id
	 * @return true when the module is on
	 */
	public static boolean on(String moduleId) {
		return CoreLib.isEnabled(moduleId);
	}

	/**
	 * Runs an action only when the module is on.
	 *
	 * @param moduleId the module id
	 * @param action   the action
	 */
	public static void runIfEnabled(String moduleId, Runnable action) {
		if (CoreLib.isEnabled(moduleId)) {
			action.run();
		}
	}
}
