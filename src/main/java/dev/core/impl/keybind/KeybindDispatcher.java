package dev.core.impl.keybind;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import dev.core.api.CoreLib;
import dev.core.api.keybind.Bind;
import dev.core.api.keybind.Keybind;

/**
 * Polls every bind once per client tick.
 *
 * <p>Polling avoids mixins into the keyboard handler, which keeps Core Lib
 * compatible with every input mod. The cost is one GLFW read per bind and per
 * held modifier, which is negligible for a few dozen binds.
 */
public final class KeybindDispatcher {
	private static final long DOUBLE_TAP_MS = 300L;

	private final KeybindManagerImpl manager;

	public KeybindDispatcher(KeybindManagerImpl manager) {
		this.manager = manager;
	}

	public void tick() {
		if (manager.capturing() == null) {
			manager.syncFromMirrors();
		}

		manager.flushVanillaOptions();

		if (manager.capturing() != null) {
			return;
		}

		Minecraft minecraft = Minecraft.getInstance();
		int modifiers = currentModifiers(minecraft);

		for (Keybind bind : manager.all()) {
			KeybindImpl impl = (KeybindImpl) bind;
			boolean pressed = isPressed(minecraft, impl.bind(), modifiers);

			if (pressed != impl.isDown()) {
				impl.updateDown(pressed);
				handleEdge(minecraft, impl, pressed);
			} else if (pressed && impl.activation() == Keybind.Activation.HOLD) {
				impl.setHeldTicks(impl.heldTicks() + 1);
				fireHold(impl);
			}
		}
	}

	private void handleEdge(Minecraft minecraft, KeybindImpl bind, boolean pressed) {
		if (!contextAllows(minecraft, bind)) {
			bind.setActive(false);
			bind.setHeldTicks(0);
			return;
		}

		switch (bind.activation()) {
			case PRESS -> {
				if (pressed) {
					firePress(bind);
				} else {
					fireRelease(bind);
				}
			}
			case RELEASE -> {
				if (!pressed) {
					fireRelease(bind);
				}
			}
			case HOLD -> {
				if (pressed) {
					bind.setHeldTicks(0);
					firePress(bind);
				} else {
					bind.setHeldTicks(0);
					fireRelease(bind);
				}
			}
			case TOGGLE -> {
				if (pressed) {
					bind.setActive(!bind.isActive());
					firePress(bind);
				} else {
					fireRelease(bind);
				}
			}
			case DOUBLE_TAP -> {
				if (pressed) {
					long now = Util.getMillis();

					if (now - bind.lastPressAt() <= DOUBLE_TAP_MS) {
						firePress(bind);
					}

					bind.setLastPressAt(now);
				}
			}
		}
	}

	private boolean contextAllows(Minecraft minecraft, Keybind bind) {
		return switch (bind.context()) {
			case ALWAYS -> true;
			case IN_GAME -> minecraft.screen == null;
			case IN_SCREEN -> minecraft.screen != null;
			case MODULE_ENABLED -> CoreLib.isEnabled(bind.moduleId());
		};
	}

	private static boolean isPressed(Minecraft minecraft, Bind bind, int modifiers) {
		if (bind.isUnbound()) {
			return false;
		}

		// A modifier key used as the primary key (Right Shift for the menu) reports itself as held.
		int self = Bind.selfModifier(bind);

		if ((bind.modifiers() & ~self) != (modifiers & ~self)) {
			return false;
		}

		if (bind.mouse()) {
			return GLFW.glfwGetMouseButton(minecraft.getWindow().handle(), bind.code()) == GLFW.GLFW_PRESS;
		}

		return GLFW.glfwGetKey(minecraft.getWindow().handle(), bind.code()) == GLFW.GLFW_PRESS;
	}

	private static int currentModifiers(Minecraft minecraft) {
		int modifiers = 0;
		long window = minecraft.getWindow().handle();

		if (GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
			|| GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS) {
			modifiers |= Bind.MOD_SHIFT;
		}

		if (GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_CONTROL) == GLFW.GLFW_PRESS
			|| GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS) {
			modifiers |= Bind.MOD_CTRL;
		}

		if (GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
			|| GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS) {
			modifiers |= Bind.MOD_ALT;
		}

		if (GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_SUPER) == GLFW.GLFW_PRESS
			|| GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_SUPER) == GLFW.GLFW_PRESS) {
			modifiers |= Bind.MOD_SUPER;
		}

		return modifiers;
	}

	private static void firePress(KeybindImpl bind) {
		bind.firePress();
	}

	private static void fireRelease(KeybindImpl bind) {
		bind.fireRelease();
	}

	private static void fireHold(KeybindImpl bind) {
		bind.fireHold(bind.heldTicks());
	}
}
