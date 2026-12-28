package dev.core.impl.keybind;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.client.KeyMapping;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.core.api.keybind.Bind;
import dev.core.api.keybind.Keybind;
import dev.core.impl.config.ConfigImpl;

/** A keybind with edge state and listeners. */
public final class KeybindImpl implements Keybind {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/Keybinds");
	private final KeybindManagerImpl manager;
	private final String moduleId;
	private final String id;
	private final String name;
	private final Bind defaultBind;
	private String description = "";
	private volatile Bind bind;
	private volatile Activation activation;
	private volatile Context context;
	private volatile boolean active;
	private volatile boolean down;
	private int heldTicks;
	private long lastPressAt;
	private final List<Listener> listeners = new CopyOnWriteArrayList<>();
	private @Nullable ConfigImpl config;
	private @Nullable String settingId;
	private @Nullable KeyMapping mirror;

	KeybindImpl(KeybindManagerImpl manager, String moduleId, String id, String name, Bind defaultBind, Bind currentBind, Activation activation, Context context) {
		this.manager = manager;
		this.moduleId = moduleId;
		this.id = id;
		this.name = name;
		this.defaultBind = (defaultBind == null ? Bind.UNBOUND : defaultBind).normalized();
		this.bind = (currentBind == null ? Bind.UNBOUND : currentBind).normalized();
		this.activation = activation == null ? Activation.PRESS : activation;
		this.context = context == null ? Context.IN_GAME : context;
	}

	@Override
	public String moduleId() {
		return moduleId;
	}

	@Override
	public String id() {
		return id;
	}

	@Override
	public String name() {
		return name;
	}

	/** @return the default bind, used by the vanilla Controls Reset button */
	Bind defaultBind() {
		return defaultBind;
	}

	@Override
	public String description() {
		return description;
	}

	@Override
	public void setDescription(String description) {
		this.description = description == null ? "" : description;
	}

	@Override
	public Bind bind() {
		return bind;
	}

	@Override
	public void setBind(Bind newBind) {
		Bind next = (newBind == null ? Bind.UNBOUND : newBind).normalized();

		if (next.equals(bind)) {
			return;
		}

		bind = next;

		if (config != null && settingId != null) {
			config.applyBind(settingId, next);
		}

		manager.onBindChanged(this);
		manager.saveLater();
	}

	@Override
	public Activation activation() {
		return activation;
	}

	@Override
	public void setActivation(Activation newActivation) {
		activation = newActivation == null ? Activation.PRESS : newActivation;
		manager.saveLater();
	}

	@Override
	public Context context() {
		return context;
	}

	@Override
	public void setContext(Context newContext) {
		context = newContext == null ? Context.IN_GAME : newContext;
		manager.saveLater();
	}

	@Override
	public boolean isBound() {
		return !bind.isUnbound();
	}

	@Override
	public boolean isDown() {
		return down;
	}

	@Override
	public boolean isActive() {
		return active;
	}

	@Override
	public void setActive(boolean newActive) {
		active = newActive;
	}

	@Override
	public void addListener(Listener listener) {
		if (listener != null) {
			listeners.add(listener);
		}
	}

	@Override
	public void removeListener(Listener listener) {
		listeners.remove(listener);
	}

	@Override
	public List<Listener> listeners() {
		return listeners;
	}

	@Override
	public boolean conflicts() {
		return manager.hasConflict(this);
	}

	void attachConfig(ConfigImpl config, String settingId) {
		this.config = config;
		this.settingId = settingId;
	}

	void updateDown(boolean isDown) {
		this.down = isDown;
	}

	int heldTicks() {
		return heldTicks;
	}

	void setHeldTicks(int ticks) {
		this.heldTicks = ticks;
	}

	long lastPressAt() {
		return lastPressAt;
	}

	void setLastPressAt(long time) {
		this.lastPressAt = time;
	}

	void firePress() {
		for (Listener listener : listeners) {
			try {
				listener.onPress();
			} catch (Throwable throwable) {
				LOGGER.error("Listener for keybind {}:{} failed on press", moduleId, id, throwable);
			}
		}
	}

	void fireRelease() {
		for (Listener listener : listeners) {
			try {
				listener.onRelease();
			} catch (Throwable throwable) {
				LOGGER.error("Listener for keybind {}:{} failed on release", moduleId, id, throwable);
			}
		}
	}

	void fireHold(int ticks) {
		for (Listener listener : listeners) {
			try {
				listener.onHold(ticks);
			} catch (Throwable throwable) {
				LOGGER.error("Listener for keybind {}:{} failed on hold", moduleId, id, throwable);
			}
		}
	}

	@Nullable
	KeyMapping mirror() {
		return mirror;
	}

	void setMirror(@Nullable KeyMapping mapping) {
		this.mirror = mapping;
	}
}
