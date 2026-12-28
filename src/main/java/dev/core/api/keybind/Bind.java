package dev.core.api.keybind;

import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;

/**
 * One key or mouse bind with optional modifiers.
 *
 * <p>{@link #UNBOUND} means the player did not assign a key.
 */
public record Bind(int code, int modifiers, boolean mouse) {
	public static final int MOD_SHIFT = GLFW.GLFW_MOD_SHIFT;
	public static final int MOD_CTRL = GLFW.GLFW_MOD_CONTROL;
	public static final int MOD_ALT = GLFW.GLFW_MOD_ALT;
	public static final int MOD_SUPER = GLFW.GLFW_MOD_SUPER;

	/** The empty bind. */
	public static final Bind UNBOUND = new Bind(-1, 0, false);

	/**
	 * A keyboard bind.
	 *
	 * @param glfwKey   a {@code GLFW.GLFW_KEY_*} value
	 * @param modifiers a mask of {@link #MOD_SHIFT}, {@link #MOD_CTRL}, {@link #MOD_ALT}
	 * @return the bind
	 */
	public static Bind key(int glfwKey, int modifiers) {
		return new Bind(glfwKey, modifiers, false);
	}

	/**
	 * A keyboard bind without modifiers.
	 *
	 * @param glfwKey a {@code GLFW.GLFW_KEY_*} value
	 * @return the bind
	 */
	public static Bind key(int glfwKey) {
		return key(glfwKey, 0);
	}

	/**
	 * A mouse bind.
	 *
	 * @param button    a {@code GLFW.GLFW_MOUSE_BUTTON_*} value
	 * @param modifiers a modifier mask
	 * @return the bind
	 */
	public static Bind mouse(int button, int modifiers) {
		return new Bind(button, modifiers, true);
	}

	/** @return true when nothing is assigned */
	public boolean isUnbound() {
		return code < 0;
	}

	/** @return a copy with different modifiers */
	public Bind withModifiers(int newModifiers) {
		return new Bind(code, newModifiers, mouse);
	}

	/**
	 * Returns the modifier bit that a bind's own key represents. Pressing a
	 * modifier key (Shift, Ctrl, Alt or Super) makes GLFW report that modifier
	 * as held, so it must not be compared as a separate modifier.
	 *
	 * @param bind the bind
	 * @return one of the {@code MOD_*} constants, or 0 for a normal key or mouse button
	 */
	public static int selfModifier(Bind bind) {
		if (bind == null || bind.mouse()) {
			return 0;
		}

		return switch (bind.code()) {
			case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT -> MOD_SHIFT;
			case GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL -> MOD_CTRL;
			case GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT -> MOD_ALT;
			case GLFW.GLFW_KEY_LEFT_SUPER, GLFW.GLFW_KEY_RIGHT_SUPER -> MOD_SUPER;
			default -> 0;
		};
	}

	/** @return a copy without the modifier bit of its own key */
	public Bind normalized() {
		int self = selfModifier(this);

		if (self == 0 || (modifiers & self) == 0) {
			return this;
		}

		return withModifiers(modifiers & ~self);
	}

	/**
	 * Parses a stored bind.
	 *
	 * @param value the serialized form
	 * @return the bind, or {@link #UNBOUND} when the text is invalid
	 */
	public static Bind parse(String value) {
		if (value == null || value.isBlank() || "U".equals(value)) {
			return UNBOUND;
		}

		try {
			String[] parts = value.split(":");

			if (parts.length != 3) {
				return UNBOUND;
			}

			return new Bind(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), "M".equals(parts[0]));
		} catch (RuntimeException exception) {
			return UNBOUND;
		}
	}

	/** @return the stored form */
	public String serialized() {
		if (isUnbound()) {
			return "U";
		}

		return (mouse ? "M" : "K") + ":" + code + ":" + modifiers;
	}

	/** @return a short display name such as {@code Ctrl+G} */
	public String displayName() {
		if (isUnbound()) {
			return "Unbound";
		}

		StringBuilder builder = new StringBuilder();

		if ((modifiers & MOD_CTRL) != 0) {
			builder.append("Ctrl+");
		}

		if ((modifiers & MOD_SHIFT) != 0) {
			builder.append("Shift+");
		}

		if ((modifiers & MOD_ALT) != 0) {
			builder.append("Alt+");
		}

		if ((modifiers & MOD_SUPER) != 0) {
			builder.append("Super+");
		}

		InputConstants.Key key = mouse
			? InputConstants.Type.MOUSE.getOrCreate(code)
			: InputConstants.Type.KEYSYM.getOrCreate(code);

		builder.append(key.getDisplayName().getString());
		return builder.toString();
	}

	/**
	 * @param otherCode      the pressed key or button
	 * @param otherModifiers the current modifiers
	 * @param otherMouse     true for a mouse button
	 * @return true when the bind matches exactly
	 */
	public boolean matches(int otherCode, int otherModifiers, boolean otherMouse) {
		if (isUnbound() || code != otherCode || mouse != otherMouse) {
			return false;
		}

		int self = selfModifier(this);
		return (modifiers & ~self) == (otherModifiers & ~self);
	}
}
