package dev.core.api.config;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Conditional visibility for a setting.
 *
 * <p>{@code builder.showIf("mode", GlintMode.WAVE)} hides the setting until
 * another setting has the given value.
 */
public final class ShowCondition {
	private final Predicate<Config> predicate;
	private final String description;

	private ShowCondition(Predicate<Config> predicate, String description) {
		this.predicate = predicate;
		this.description = description;
	}

	/**
	 * Shows a setting when another setting equals a value.
	 *
	 * @param settingId the other setting id
	 * @param expected  the expected value
	 * @return the condition
	 */
	public static ShowCondition equals(String settingId, Object expected) {
		Objects.requireNonNull(settingId, "settingId");
		return new ShowCondition(
			config -> {
				Setting<?> other = config.setting(settingId);

				if (other == null) {
					return false;
				}

				Object value = other.value();

				if (expected instanceof Number && value instanceof Number) {
					return Double.compare(((Number) expected).doubleValue(), ((Number) value).doubleValue()) == 0;
				}

				return Objects.equals(expected, value);
			},
			settingId + " == " + expected
		);
	}

	/**
	 * Shows a setting when a custom condition passes.
	 *
	 * @param predicate the condition, evaluated on the client thread
	 * @return the condition
	 */
	public static ShowCondition test(Predicate<Config> predicate) {
		Objects.requireNonNull(predicate, "predicate");
		return new ShowCondition(predicate, "custom");
	}

	/**
	 * @param config the config
	 * @return true when the setting should be visible
	 */
	public boolean test(Config config) {
		return predicate.test(config);
	}

	@Override
	public String toString() {
		return "ShowCondition[" + description + "]";
	}
}
