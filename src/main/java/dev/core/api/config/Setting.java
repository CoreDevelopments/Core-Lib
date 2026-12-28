package dev.core.api.config;

import java.util.List;

import org.jetbrains.annotations.Nullable;

/**
 * A live setting inside a {@link Config}.
 *
 * <p>Settings are stored in a value array. Reading one does not allocate and
 * does not use a map, which makes settings safe on hot paths.
 *
 * @param <T> the value type
 */
public interface Setting<T> {
	/** @return the declaration */
	SettingSpec<T> spec();

	/** @return the owning config */
	Config config();

	/** @return the setting id */
	default String id() {
		return spec().id();
	}

	/** @return the display name */
	default String label() {
		return spec().label();
	}

	/** @return the tooltip text */
	default String description() {
		return spec().description();
	}

	/** @return the category header */
	default String category() {
		return spec().category();
	}

	/** @return the collapsible group, or an empty string */
	default String group() {
		return spec().group();
	}

	/** @return true when the group header can collapse */
	default boolean groupCollapsible() {
		return spec().groupCollapsible();
	}

	/** @return the setting type */
	default SettingType type() {
		return spec().type();
	}

	/** @return the current value */
	T value();

	/** @return the default value */
	default T defaultValue() {
		return spec().defaultValue();
	}

	/**
	 * Stores a value after validation.
	 *
	 * @param value the new value
	 * @return true when the value was accepted
	 */
	boolean setValue(T value);

	/** Restores the default value. */
	void reset();

	/** @return true when the setting passes its {@link ShowCondition} */
	boolean isVisible();

	/** @return the enum names or multi-select options */
	default List<String> options() {
		return spec().options();
	}

	default float min() {
		return spec().min();
	}

	default float max() {
		return spec().max();
	}

	default float step() {
		return spec().step();
	}

	default String unit() {
		return spec().unit();
	}

	default boolean requiresRestart() {
		return spec().requiresRestart();
	}

	default boolean requiresReload() {
		return spec().requiresReload();
	}

	/** @return the validation error of the current value, or {@code null} */
	@Nullable
	default String validationError() {
		Validator<T> validator = spec().validator();
		return validator == null ? null : validator.validate(value());
	}
}
