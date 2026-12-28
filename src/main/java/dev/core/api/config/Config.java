package dev.core.api.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.core.api.keybind.Bind;
import org.jetbrains.annotations.Nullable;

/**
 * The settings of one module.
 *
 * <h2>Fast reads</h2>
 * Get typed handles once, then read them on the hot path. A handle holds an
 * array slot, so {@code strength.get()} does no map lookup and allocates nothing:
 * <pre>{@code
 * private final Config.FloatValue strength = config.number("strength");
 *
 * void render() {
 *     float value = strength.get();
 * }
 * }</pre>
 * The string based {@link #getBoolean(String)} and friends are convenient for
 * setup code, not for every frame.
 *
 * <p>Files live at {@code config/corelib/<module_id>.json}. Changes save after a
 * short debounce on a background thread.
 */
public interface Config {
	/** A cached boolean handle. */
	interface BooleanValue {
		String id();

		boolean get();

		void set(boolean value);
	}

	/** A cached integer handle. */
	interface IntValue {
		String id();

		int get();

		void set(int value);
	}

	/** A cached float handle. */
	interface FloatValue {
		String id();

		float get();

		void set(float value);
	}

	/** The color animation mode of a color setting. */
	enum Animation {
		STATIC,
		RAINBOW,
		GRADIENT
	}

	/** A cached ARGB color handle. */
	interface ColorValue {
		String id();

		int get();

		void set(int argb);

		/** @return the base color blended or cycled for the given time */
		int animated(float seconds);

		Animation animation();

		int secondary();

		void setAnimation(Animation animation, int secondaryArgb);
	}

	/** A cached string handle. */
	interface StringValue {
		String id();

		String get();

		void set(String value);
	}

	/** A cached enum handle. */
	interface EnumValue<E extends Enum<E>> {
		String id();

		E get();

		void set(E value);

		List<E> constants();
	}

	/** A cached keybind handle. */
	interface BindValue {
		String id();

		Bind get();

		void set(Bind value);
	}

	/** A cached list-of-strings handle. */
	interface ListValue {
		String id();

		List<String> get();

		void set(List<String> value);

		void add(String value);

		void remove(String value);
	}

	/** A cached multi-select handle. */
	interface MultiSelectValue {
		String id();

		Set<String> get();

		void set(Set<String> value);

		boolean has(String option);

		void toggle(String option);

		List<String> options();
	}

	/** @return the owning module id */
	String moduleId();

	/** @return the schema version this config was built with */
	int schemaVersion();

	// Cached handles.

	BooleanValue bool(String id);

	IntValue integer(String id);

	FloatValue number(String id);

	ColorValue color(String id);

	StringValue string(String id);

	<E extends Enum<E>> EnumValue<E> enumValue(String id, Class<E> enumClass);

	BindValue bind(String id);

	ListValue list(String id);

	MultiSelectValue multiSelect(String id);

	// Direct reads. Fine for setup, slower on hot paths.

	boolean getBoolean(String id);

	int getInt(String id);

	float getFloat(String id);

	String getString(String id);

	int getColor(String id);

	/** @return every declared setting with a stored value */
	List<Setting<?>> settings();

	/**
	 * Returns every declared row in order: settings plus button, label and
	 * separator rows. Use {@link #setting(String)} to read the live setting for
	 * a normal setting row.
	 *
	 * @return every declared row
	 */
	default List<SettingSpec<?>> rows() {
		List<SettingSpec<?>> rows = new ArrayList<>();

		for (Setting<?> setting : settings()) {
			rows.add(setting.spec());
		}

		return List.copyOf(rows);
	}

	/** @return the setting, or {@code null} */
	@Nullable
	Setting<?> setting(String id);

	/**
	 * @param id the setting id
	 * @return the setting
	 * @throws IllegalArgumentException when it does not exist
	 */
	Setting<?> require(String id);

	/** @return true when a setting with this id exists */
	boolean has(String id);

	/**
	 * Sets a raw value. Used by profiles, the UI and imports.
	 *
	 * @param id    the setting id
	 * @param value the value; must match the setting type
	 * @return true when the value was accepted
	 */
	boolean set(String id, @Nullable Object value);

	/** @return the raw value */
	@Nullable
	Object get(String id);

	/** Restores one setting to its default. */
	boolean reset(String id);

	/** Restores every editable setting to its default. */
	void resetAll();

	/** Saves now, on the IO thread. */
	void save();

	/** Reloads from disk, keeping the current values on parse errors. */
	void reload();

	/** Adds a listener that runs on the client thread after any change. */
	void addChangeListener(Runnable listener);

	/** Removes a change listener. */
	void removeChangeListener(Runnable listener);

	/** @return a copy of all stored values, by setting id */
	Map<String, Object> snapshot();

	/** Applies a snapshot, skipping unknown settings. */
	void apply(Map<String, Object> values);

	/** @return JSON for export */
	String exportJson();

	/**
	 * Imports JSON.
	 *
	 * @param json  the JSON text
	 * @param merge true to keep settings missing from the JSON
	 */
	void importJson(String json, boolean merge);

	/** @return the number of declared settings */
	int count();

	/** @return the number of change listeners */
	int listenerCount();
}
