package dev.core.api.config;

import org.jetbrains.annotations.Nullable;

/**
 * Checks a value before it is stored.
 *
 * @param <T> the value type
 */
@FunctionalInterface
public interface Validator<T> {
	/**
	 * @param value the candidate value
	 * @return an error message, or {@code null} when the value is valid
	 */
	@Nullable
	String validate(T value);
}
