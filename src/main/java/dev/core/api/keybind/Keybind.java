package dev.core.api.keybind;

import java.util.List;

/**
 * A rebindable keybind owned by a module.
 *
 * <p>Binds appear on the Keybinds page, and optionally in the vanilla Controls
 * screen when the "Mirror in vanilla Controls" setting is on.
 */
public interface Keybind {
	/** How a bind activates. */
	enum Activation {
		/** Fires once when pressed. */
		PRESS,
		/** Fires once when released. */
		RELEASE,
		/** Fires {@code onHold(ticks)} for every tick the bind is held. */
		HOLD,
		/** Press flips the active state. */
		TOGGLE,
		/** Two presses within 300 ms fire once. */
		DOUBLE_TAP
	}

	/** When a bind is allowed to fire. */
	enum Context {
		/** In game and in screens. */
		ALWAYS,
		/** Only while no screen is open. */
		IN_GAME,
		/** Only while a screen is open. */
		IN_SCREEN,
		/** Only when the owning module is enabled. */
		MODULE_ENABLED
	}

	/** Callbacks for a bind. */
	interface Listener {
		default void onPress() {
		}

		default void onRelease() {
		}

		/** @param ticks how long the bind has been held */
		default void onHold(int ticks) {
		}
	}

	/** @return the owning module id */
	String moduleId();

	/** @return the bind id, unique inside the module */
	String id();

	/** @return the display name */
	String name();

	/** @return the tooltip text, may be empty */
	String description();

	/** Changes the tooltip text. */
	void setDescription(String description);

	/** @return the current bind */
	Bind bind();

	/** Replaces the bind and saves. */
	void setBind(Bind bind);

	/** @return the activation mode */
	Activation activation();

	/** Changes the activation mode. */
	void setActivation(Activation activation);

	/** @return the context rule */
	Context context();

	/** Changes the context rule. */
	void setContext(Context context);

	/** @return true when a key or button is assigned */
	boolean isBound();

	/** @return true while the physical key is down */
	boolean isDown();

	/** @return true when the toggle state is on */
	boolean isActive();

	/** Turns a toggle bind on or off. */
	void setActive(boolean active);

	/** Adds a listener. */
	void addListener(Listener listener);

	/** Removes a listener. */
	void removeListener(Listener listener);

	/** @return the listeners of this bind */
	List<Listener> listeners();

	/** @return true when another bind uses the same combo */
	boolean conflicts();
}
