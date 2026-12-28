package dev.core.impl.notify;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;

import net.minecraft.util.Util;

import dev.core.api.notify.NotificationType;
import dev.core.api.notify.Notifier;
import dev.core.impl.notify.ToastRenderer;
import dev.core.impl.util.Io;

/**
 * The toast stack. Toasts are drawn by Dear ImGui in {@link ToastRenderer}, so
 * they appear in every screen and over the title screen too.
 */
public final class NotifierImpl implements Notifier {
	private static final int MAX_TOASTS = 5;
	private static volatile NotifierImpl active;
	private final Deque<Toast> toasts = new ArrayDeque<>();
	private final Path file = Io.baseDir().resolve("notifications.json");
	private Position position = Position.TOP_RIGHT;
	private int duration = 3600;
	private boolean enabled = true;
	private ScheduledFuture<?> pendingSave;

	public NotifierImpl() {
		active = this;
		JsonObject json = Io.readObject(file);

		if (json != null) {
			try {
				position = Position.valueOf(json.has("position") ? json.get("position").getAsString() : "TOP_RIGHT");
			} catch (RuntimeException exception) {
				position = Position.TOP_RIGHT;
			}

			duration = json.has("duration") ? json.get("duration").getAsInt() : 3600;
			duration = Math.max(1000, Math.min(15000, duration));
			enabled = !json.has("enabled") || json.get("enabled").getAsBoolean();
		}
	}

	/** @return the installed notifier, or {@code null} before Core Lib starts */
	public static NotifierImpl active() {
		return active;
	}

	@Override
	public void show(NotificationType type, String title, String message) {
		show(type, title, message, duration);
	}

	@Override
	public void show(NotificationType type, String title, String message, int durationMs) {
		if (!enabled) {
			return;
		}

		if (title == null || title.isBlank()) {
			title = type == null ? "Core Lib" : type.name();
		}

		toasts.addFirst(new Toast(type == null ? NotificationType.INFO : type, title, message == null ? "" : message, Util.getMillis(), Math.max(1000, Math.min(15000, durationMs))));

		while (toasts.size() > MAX_TOASTS) {
			toasts.removeLast();
		}
	}

	@Override
	public void clear() {
		toasts.clear();
	}

	@Override
	public int count() {
		prune(Util.getMillis());
		return toasts.size();
	}

	@Override
	public int defaultDuration() {
		return duration;
	}

	@Override
	public void setDefaultDuration(int durationMs) {
		duration = Math.max(1000, Math.min(15000, durationMs));
		saveLater();
	}

	@Override
	public Position position() {
		return position;
	}

	@Override
	public void setPosition(Position newPosition) {
		position = newPosition == null ? Position.TOP_RIGHT : newPosition;
		saveLater();
	}

	@Override
	public boolean enabled() {
		return enabled;
	}

	@Override
	public void setEnabled(boolean enabled) {
		if (this.enabled == enabled) {
			return;
		}

		this.enabled = enabled;

		if (!enabled) {
			toasts.clear();
		}

		saveLater();
	}

	/** @return true when at least one toast is still on screen */
	public boolean hasActive() {
		if (!enabled) {
			return false;
		}

		prune(Util.getMillis());
		return !toasts.isEmpty();
	}

	/**
	 * @param now current time from {@link Util#getMillis()}
	 * @return every toast that is still visible, newest first
	 */
	public List<Toast> activeToasts(long now) {
		if (!enabled) {
			return List.of();
		}

		prune(now);
		return new ArrayList<>(toasts);
	}

	/** Removes one toast, used when the player clicks it. */
	public void dismiss(Toast toast) {
		Iterator<Toast> iterator = toasts.iterator();

		while (iterator.hasNext()) {
			if (iterator.next() == toast) {
				iterator.remove();
				return;
			}
		}
	}

	private void prune(long now) {
		toasts.removeIf(toast -> now >= toast.createdAt + toast.durationMs + ToastRenderer.FADE_OUT_MS + 120L);
	}

	private void saveLater() {
		if (pendingSave != null) {
			pendingSave.cancel(false);
		}

		pendingSave = Io.executor().schedule(() -> {
			JsonObject json = new JsonObject();
			json.addProperty("schema", 1);
			json.addProperty("enabled", enabled);
			json.addProperty("position", position.name());
			json.addProperty("duration", duration);
			Io.writeAsync(file, json);
		}, 300L, TimeUnit.MILLISECONDS);
	}

	/** One queued toast. */
	public record Toast(NotificationType type, String title, String message, long createdAt, int durationMs) {
	}
}
