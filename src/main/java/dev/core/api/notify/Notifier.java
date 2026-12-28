package dev.core.api.notify;

/**
 * The toast stack: info, success, warning and error messages.
 *
 * <p>Core Lib uses it for module toggles, profile changes and errors. Modules
 * can call {@code CoreLib.notify(...)} too.
 */
public interface Notifier {
	/**
	 * Shows a toast with the default duration.
	 *
	 * @param type    the type
	 * @param title   the title
	 * @param message the body
	 */
	void show(NotificationType type, String title, String message);

	/**
	 * Shows a toast.
	 *
	 * @param type       the type
	 * @param title      the title
	 * @param message    the body
	 * @param durationMs how long it stays, in milliseconds
	 */
	void show(NotificationType type, String title, String message, int durationMs);

	/** Removes every toast. */
	void clear();

	/** @return the number of visible toasts */
	int count();

	/** @return the configured duration in milliseconds */
	int defaultDuration();

	/** Sets the default duration (1000 to 15000 ms). */
	void setDefaultDuration(int durationMs);

	/** @return the configured position */
	Position position();

	/** Sets the toast position. */
	void setPosition(Position position);

	/** @return true when notifications are shown */
	boolean enabled();

	/** Turns notifications on or off. Turning them off removes visible toasts. */
	void setEnabled(boolean enabled);

	/** Where toasts appear. */
	enum Position {
		TOP_LEFT,
		TOP_RIGHT,
		BOTTOM_LEFT,
		BOTTOM_RIGHT
	}
}
