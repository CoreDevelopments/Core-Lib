package dev.core.api.config;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import dev.core.api.keybind.Bind;
import dev.core.api.keybind.Keybind;
import org.jetbrains.annotations.Nullable;

/**
 * The declaration of a setting. {@link ConfigBuilder} creates these.
 *
 * @param <T> the value type
 */
public final class SettingSpec<T> {
	private final String id;
	private final SettingType type;
	private final T defaultValue;
	private final Class<T> valueClass;
	private String label;
	private String description = "";
	private String category = "General";
	private String group = "";
	private boolean groupCollapsible;
	private List<String> options = List.of();
	private float min;
	private float max = 1.0F;
	private float step;
	private String unit = "";
	private @Nullable Validator<T> validator;
	private @Nullable Consumer<T> onChange;
	private boolean requiresRestart;
	private boolean requiresReload;
	private @Nullable ShowCondition visible;
	private @Nullable Runnable action;
	private Keybind.Activation activation = Keybind.Activation.PRESS;
	private Keybind.Context context = Keybind.Context.IN_GAME;

	SettingSpec(String id, SettingType type, T defaultValue, Class<T> valueClass) {
		this.id = id;
		this.type = type;
		this.defaultValue = defaultValue;
		this.valueClass = valueClass;
		this.label = humanize(id);
	}

	/** @return a readable label from a snake_case id */
	public static String humanize(String value) {
		String[] words = value.replace('_', ' ').replace('-', ' ').trim().split("\\s+");
		StringBuilder builder = new StringBuilder();

		for (String word : words) {
			if (word.isEmpty()) {
				continue;
			}

			if (!builder.isEmpty()) {
				builder.append(' ');
			}

			builder.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
		}

		return builder.toString();
	}

	public String id() {
		return id;
	}

	public SettingType type() {
		return type;
	}

	public T defaultValue() {
		return defaultValue;
	}

	public Class<T> valueClass() {
		return valueClass;
	}

	public String label() {
		return label;
	}

	public SettingSpec<T> label(String value) {
		this.label = value == null || value.isBlank() ? humanize(id) : value;
		return this;
	}

	/** Sets the text of a button, label or separator row. Blank text stays blank. */
	SettingSpec<T> rowText(String value) {
		this.label = value == null ? "" : value;
		return this;
	}

	public String description() {
		return description;
	}

	public SettingSpec<T> description(String value) {
		this.description = value == null ? "" : value;
		return this;
	}

	public String category() {
		return category;
	}

	public SettingSpec<T> category(String value) {
		this.category = value == null || value.isBlank() ? "General" : value;
		return this;
	}

	public String group() {
		return group;
	}

	public boolean groupCollapsible() {
		return groupCollapsible;
	}

	public SettingSpec<T> group(String value, boolean collapsible) {
		this.group = value == null ? "" : value;
		this.groupCollapsible = collapsible;
		return this;
	}

	public List<String> options() {
		return options;
	}

	public SettingSpec<T> options(List<String> value) {
		this.options = value == null ? List.of() : new ArrayList<>(value);
		return this;
	}

	public float min() {
		return min;
	}

	public float max() {
		return max;
	}

	public float step() {
		return step;
	}

	public String unit() {
		return unit;
	}

	public SettingSpec<T> range(float newMin, float newMax, float newStep) {
		this.min = newMin;
		this.max = Math.max(newMin, newMax);
		this.step = Math.max(0.0F, newStep);
		return this;
	}

	public SettingSpec<T> unit(String value) {
		this.unit = value == null ? "" : value;
		return this;
	}

	@Nullable
	public Validator<T> validator() {
		return validator;
	}

	public SettingSpec<T> validator(@Nullable Validator<T> value) {
		this.validator = value;
		return this;
	}

	@Nullable
	public Consumer<T> onChange() {
		return onChange;
	}

	public SettingSpec<T> onChange(@Nullable Consumer<T> value) {
		this.onChange = value;
		return this;
	}

	public boolean requiresRestart() {
		return requiresRestart;
	}

	public SettingSpec<T> requiresRestart(boolean value) {
		this.requiresRestart = value;
		return this;
	}

	public boolean requiresReload() {
		return requiresReload;
	}

	public SettingSpec<T> requiresReload(boolean value) {
		this.requiresReload = value;
		return this;
	}

	@Nullable
	public ShowCondition visible() {
		return visible;
	}

	public SettingSpec<T> visible(@Nullable ShowCondition value) {
		this.visible = value;
		return this;
	}

	@Nullable
	public Runnable action() {
		return action;
	}

	public SettingSpec<T> action(@Nullable Runnable value) {
		this.action = value;
		return this;
	}

	public Keybind.Activation activation() {
		return activation;
	}

	public SettingSpec<T> activation(Keybind.Activation value) {
		this.activation = value == null ? Keybind.Activation.PRESS : value;
		return this;
	}

	public Keybind.Context context() {
		return context;
	}

	public SettingSpec<T> context(Keybind.Context value) {
		this.context = value == null ? Keybind.Context.IN_GAME : value;
		return this;
	}

	/** @return the default bind for a KEYBIND setting */
	public Bind defaultBind() {
		return defaultValue instanceof Bind bind ? bind : Bind.UNBOUND;
	}
}
