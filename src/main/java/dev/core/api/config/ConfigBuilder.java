package dev.core.api.config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

import dev.core.api.CoreLib;
import dev.core.api.keybind.Bind;
import dev.core.api.keybind.Keybind;
import org.jetbrains.annotations.Nullable;

/**
 * Declares a module's settings and builds the live {@link Config}.
 *
 * <p>Every setting method returns a {@link SettingBuilder}, which extends this
 * class. That keeps the chain readable and lets you set per-setting options:
 * <pre>{@code
 * Config config = ConfigBuilder.create("my_feature")
 *     .category("General")
 *     .toggle("enabled_in_gui", true)
 *         .description("Show the feature in inventory screens")
 *     .slider("strength", 1.0, 0.0, 2.0)
 *         .step(0.05)
 *         .unit("x")
 *     .color("primary", 0xFFFFFFFF)
 *     .enumValue("mode", Mode.SIMPLE)
 *     .keybind("open_menu", GLFW.GLFW_KEY_G)
 *     .build();
 * }</pre>
 */
public class ConfigBuilder {
	private final State state;

	private ConfigBuilder(State state) {
		this.state = state;
	}

	/**
	 * Starts a config.
	 *
	 * @param moduleId the owning module id
	 * @return the builder
	 */
	public static ConfigBuilder create(String moduleId) {
		if (moduleId == null || moduleId.isBlank()) {
			throw new IllegalArgumentException("moduleId must not be blank");
		}

		return new ConfigBuilder(new State(moduleId));
	}

	/**
	 * Sets the schema version written into the file. Bump it and use
	 * {@code ConfigPersistence.migrate} on the implementation side when the shape
	 * of stored values changes.
	 *
	 * @param version the version, starting at 1
	 * @return this builder
	 */
	public ConfigBuilder schemaVersion(int version) {
		state.schemaVersion = Math.max(1, version);
		return this;
	}

	/**
	 * Starts a category section.
	 *
	 * @param name the section name
	 * @return this builder
	 */
	public ConfigBuilder category(String name) {
		state.category = name == null || name.isBlank() ? "General" : name;
		state.group = "";
		state.groupCollapsible = false;
		return this;
	}

	/**
	 * Starts a collapsible group inside the current category.
	 *
	 * @param name the group name
	 * @return this builder
	 */
	public ConfigBuilder group(String name) {
		return group(name, true);
	}

	/**
	 * Starts a group inside the current category.
	 *
	 * @param name        the group name
	 * @param collapsible true when the header can collapse
	 * @return this builder
	 */
	public ConfigBuilder group(String name, boolean collapsible) {
		state.group = name == null ? "" : name;
		state.groupCollapsible = collapsible;
		return this;
	}

	/**
	 * Adds a boolean toggle.
	 *
	 * @param id           the setting id
	 * @param defaultValue the default
	 * @return the setting builder
	 */
	public SettingBuilder<Boolean> toggle(String id, boolean defaultValue) {
		SettingSpec<Boolean> spec = new SettingSpec<>(requireId(id), SettingType.TOGGLE, defaultValue, Boolean.class);
		return add(spec);
	}

	/**
	 * Adds an integer slider.
	 *
	 * @param id           the setting id
	 * @param defaultValue the default
	 * @param min          the minimum
	 * @param max          the maximum
	 * @return the setting builder
	 */
	public SettingBuilder<Integer> intSlider(String id, int defaultValue, int min, int max) {
		return intSlider(id, defaultValue, min, max, 1);
	}

	/**
	 * Adds an integer slider with a step.
	 *
	 * @return the setting builder
	 */
	public SettingBuilder<Integer> intSlider(String id, int defaultValue, int min, int max, int step) {
		int safeMin = Math.min(min, max);
		int safeMax = Math.max(min, max);
		int safeDefault = Math.max(safeMin, Math.min(safeMax, defaultValue));
		SettingSpec<Integer> spec = new SettingSpec<>(requireId(id), SettingType.INT_SLIDER, safeDefault, Integer.class);
		spec.range(safeMin, safeMax, Math.max(1, step));
		return add(spec);
	}

	/**
	 * Adds a float slider.
	 *
	 * @param id           the setting id
	 * @param defaultValue the default
	 * @param min          the minimum
	 * @param max          the maximum
	 * @return the setting builder
	 */
	public SettingBuilder<Float> slider(String id, double defaultValue, double min, double max) {
		return slider(id, defaultValue, min, max, 0.0, "");
	}

	/**
	 * Adds a float slider with a step and a unit label.
	 *
	 * @return the setting builder
	 */
	public SettingBuilder<Float> slider(String id, double defaultValue, double min, double max, double step, String unit) {
		float safeMin = (float) Math.min(min, max);
		float safeMax = (float) Math.max(min, max);
		float safeDefault = (float) Math.max(safeMin, Math.min(safeMax, defaultValue));
		SettingSpec<Float> spec = new SettingSpec<>(requireId(id), SettingType.FLOAT_SLIDER, safeDefault, Float.class);
		spec.range(safeMin, safeMax, (float) Math.max(0.0, step)).unit(unit);
		return add(spec);
	}

	/**
	 * Adds an ARGB color picker.
	 *
	 * @param id           the setting id
	 * @param defaultValue the default color
	 * @return the setting builder
	 */
	public SettingBuilder<Integer> color(String id, int defaultValue) {
		SettingSpec<Integer> spec = new SettingSpec<>(requireId(id), SettingType.COLOR, defaultValue, Integer.class);
		return add(spec);
	}

	/**
	 * Adds an enum dropdown.
	 *
	 * @param id           the setting id
	 * @param defaultValue the default constant
	 * @param <E>          the enum type
	 * @return the setting builder
	 */
	public <E extends Enum<E>> SettingBuilder<E> enumValue(String id, E defaultValue) {
		Objects.requireNonNull(defaultValue, "defaultValue");
		@SuppressWarnings("unchecked")
		Class<E> type = (Class<E>) defaultValue.getDeclaringClass();
		SettingSpec<E> spec = new SettingSpec<>(requireId(id), SettingType.ENUM, defaultValue, type);
		List<String> names = new ArrayList<>();

		for (E constant : type.getEnumConstants()) {
			names.add(constant.name());
		}

		spec.options(names);
		return add(spec);
	}

	/**
	 * Adds a single line text field.
	 *
	 * @return the setting builder
	 */
	public SettingBuilder<String> text(String id, String defaultValue) {
		SettingSpec<String> spec = new SettingSpec<>(requireId(id), SettingType.TEXT, defaultValue == null ? "" : defaultValue, String.class);
		return add(spec);
	}

	/**
	 * Adds a keybind. Also registers the bind in the keybind manager.
	 *
	 * @param id         the setting and bind id
	 * @param defaultKey a {@code GLFW.GLFW_KEY_*} value
	 * @return the setting builder
	 */
	public SettingBuilder<Bind> keybind(String id, int defaultKey) {
		return keybind(id, Bind.key(defaultKey));
	}

	/**
	 * Adds a keybind with modifiers.
	 *
	 * @return the setting builder
	 */
	public SettingBuilder<Bind> keybind(String id, int defaultKey, int modifiers) {
		return keybind(id, Bind.key(defaultKey, modifiers));
	}

	/**
	 * Adds a keybind with a custom default.
	 *
	 * @return the setting builder
	 */
	public SettingBuilder<Bind> keybind(String id, Bind defaultBind) {
		SettingSpec<Bind> spec = new SettingSpec<>(requireId(id), SettingType.KEYBIND, defaultBind == null ? Bind.UNBOUND : defaultBind, Bind.class);
		return add(spec);
	}

	/**
	 * Adds a checklist.
	 *
	 * @param id           the setting id
	 * @param options      the selectable options
	 * @param defaults     the selected defaults
	 * @return the setting builder
	 */
	public SettingBuilder<Set<String>> multiSelect(String id, List<String> options, String... defaults) {
		@SuppressWarnings("unchecked")
		Class<Set<String>> setType = (Class<Set<String>>) (Class<?>) Set.class;
		SettingSpec<Set<String>> spec = new SettingSpec<>(requireId(id), SettingType.MULTI_SELECT, Set.of(defaults), setType);
		List<String> safeOptions = options == null ? List.of() : new ArrayList<>(options);

		for (String value : defaults) {
			if (!safeOptions.contains(value)) {
				safeOptions.add(value);
			}
		}

		spec.options(safeOptions);
		return add(spec);
	}

	/**
	 * Adds a list of strings that the player can edit.
	 *
	 * @param id       the setting id
	 * @param defaults the default entries
	 * @return the setting builder
	 */
	public SettingBuilder<List<String>> list(String id, String... defaults) {
		@SuppressWarnings("unchecked")
		Class<List<String>> listType = (Class<List<String>>) (Class<?>) List.class;
		SettingSpec<List<String>> spec = new SettingSpec<>(requireId(id), SettingType.LIST, List.of(defaults), listType);
		return add(spec);
	}

	/**
	 * Adds a button that runs an action. Buttons are not stored. Rows are placed
	 * in the current category and group.
	 *
	 * @param label  the button text
	 * @param action the action, on the client thread
	 * @return this builder
	 */
	public ConfigBuilder button(String label, Runnable action) {
		SettingSpec<Object> spec = syntheticSpec(SettingType.BUTTON, "button");
		spec.rowText(label).action(action);
		state.specs.add(spec);
		return this;
	}

	/**
	 * Adds a read-only text line. Rows are placed in the current category and group.
	 *
	 * @param text the text
	 * @return this builder
	 */
	public ConfigBuilder label(String text) {
		SettingSpec<Object> spec = syntheticSpec(SettingType.LABEL, "label");
		spec.rowText(text);
		state.specs.add(spec);
		return this;
	}

	/**
	 * Adds a horizontal separator. Rows are placed in the current category and group.
	 *
	 * @return this builder
	 */
	public ConfigBuilder separator() {
		SettingSpec<Object> spec = syntheticSpec(SettingType.SEPARATOR, "separator");
		state.specs.add(spec);
		return this;
	}

	/** Creates a button, label or separator row in the current category and group. */
	private SettingSpec<Object> syntheticSpec(SettingType type, String prefix) {
		SettingSpec<Object> spec = new SettingSpec<>(nextSyntheticId(prefix), type, null, Object.class);
		spec.rowText("").category(state.category).group(state.group, state.groupCollapsible);
		return spec;
	}

	/**
	 * Builds the config and loads its file.
	 *
	 * @return the live config
	 */
	public Config build() {
		validate();
		return CoreLib.configs().create(this);
	}

	/** @return the module id */
	public String moduleId() {
		return state.moduleId;
	}

	/** @return the schema version */
	public int schemaVersion() {
		return state.schemaVersion;
	}

	/** @return all declared settings, in order */
	public List<SettingSpec<?>> specs() {
		return List.copyOf(state.specs);
	}

	private <T> SettingBuilder<T> add(SettingSpec<T> spec) {
		state.specs.add(spec);
		return new SettingBuilder<>(state, spec);
	}

	private String nextSyntheticId(String prefix) {
		state.syntheticCounter++;
		return "__" + prefix + "_" + state.syntheticCounter;
	}

	private static String requireId(String id) {
		if (id == null || id.isBlank()) {
			throw new IllegalArgumentException("Setting id must not be blank");
		}

		if (id.startsWith("__")) {
			throw new IllegalArgumentException("Setting ids starting with __ are reserved: " + id);
		}

		return id;
	}

	private void validate() {
		Set<String> ids = new HashSet<>();

		for (SettingSpec<?> spec : state.specs) {
			if (spec.type() == SettingType.BUTTON || spec.type() == SettingType.LABEL || spec.type() == SettingType.SEPARATOR) {
				continue;
			}

			if (!ids.add(spec.id())) {
				throw new IllegalArgumentException("Duplicate setting id '" + spec.id() + "' in module " + state.moduleId);
			}
		}
	}

	private static final class State {
		private final String moduleId;
		private final List<SettingSpec<?>> specs = new ArrayList<>();
		private int schemaVersion = 1;
		private String category = "General";
		private String group = "";
		private boolean groupCollapsible;
		private int syntheticCounter;

		private State(String moduleId) {
			this.moduleId = moduleId;
		}
	}

	/**
	 * A builder for one setting. It extends {@link ConfigBuilder}, so setting
	 * methods can be chained directly after an option.
	 *
	 * <p>Use {@link #title(String)} to set the display name. The
	 * {@link ConfigBuilder} row methods ({@code label}, {@code button},
	 * {@code separator}) add new rows after the setting.
	 *
	 * @param <T> the value type
	 */
	public static final class SettingBuilder<T> extends ConfigBuilder {
		private final SettingSpec<T> spec;

		private SettingBuilder(State state, SettingSpec<T> spec) {
			super(state);
			this.spec = spec;
			spec.category(state.category).group(state.group, state.groupCollapsible);
		}

		/** @return the declaration being edited */
		public SettingSpec<T> spec() {
			return spec;
		}

		/** Sets the display name. The default name comes from the setting id. */
		public SettingBuilder<T> title(String title) {
			spec.label(title);
			return this;
		}

		/** Sets the tooltip text. */
		public SettingBuilder<T> description(String description) {
			spec.description(description);
			return this;
		}

		/** Sets a validator. */
		public SettingBuilder<T> validator(@Nullable Validator<T> validator) {
			spec.validator(validator);
			return this;
		}

		/** Sets a callback for value changes. */
		public SettingBuilder<T> onChange(@Nullable Consumer<T> onChange) {
			spec.onChange(onChange);
			return this;
		}

		/** Sets a callback for value changes. */
		public SettingBuilder<T> onChange(Runnable onChange) {
			spec.onChange(value -> onChange.run());
			return this;
		}

		/** Marks the setting as needing a game restart. */
		public SettingBuilder<T> restartRequired() {
			spec.requiresRestart(true);
			return this;
		}

		/** Marks the setting as needing a resource reload. */
		public SettingBuilder<T> reloadRequired() {
			spec.requiresReload(true);
			return this;
		}

		/** Shows the setting only when another setting equals a value. */
		public SettingBuilder<T> showIf(String otherSettingId, Object expectedValue) {
			spec.visible(ShowCondition.equals(otherSettingId, expectedValue));
			return this;
		}

		/** Shows the setting only when a predicate passes. */
		public SettingBuilder<T> showIf(Predicate<Config> predicate) {
			spec.visible(ShowCondition.test(predicate));
			return this;
		}

		/** Sets the slider step. */
		public SettingBuilder<T> step(double step) {
			spec.range(spec.min(), spec.max(), (float) Math.max(0.0, step));
			return this;
		}

		/** Sets the slider unit label. */
		public SettingBuilder<T> unit(String unit) {
			spec.unit(unit);
			return this;
		}

		/** Sets the options of a multi-select. */
		public SettingBuilder<T> options(List<String> options) {
			spec.options(options);
			return this;
		}

		/** Sets the activation mode of a keybind setting. */
		public SettingBuilder<T> activation(Keybind.Activation activation) {
			spec.activation(activation);
			return this;
		}

		/** Sets the context rule of a keybind setting. */
		public SettingBuilder<T> context(Keybind.Context context) {
			spec.context(context);
			return this;
		}
	}
}
