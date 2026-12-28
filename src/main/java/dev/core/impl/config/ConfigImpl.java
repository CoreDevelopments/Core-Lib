package dev.core.impl.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dev.core.api.CoreLib;
import dev.core.api.config.Config;
import dev.core.api.config.ConfigRegistry;
import dev.core.api.config.Setting;
import dev.core.api.config.SettingSpec;
import dev.core.api.config.SettingType;
import dev.core.api.keybind.Bind;
import dev.core.impl.util.Colors;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Config backed by an object array.
 *
 * <p>Writes happen on the client thread. Snapshots for file IO copy values
 * while synchronized, so the IO thread never sees a half updated list.
 */
public final class ConfigImpl implements Config {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/Config");

	private final String moduleId;
	private final int declaredSchema;
	private final List<SettingImpl<?>> settings = new ArrayList<>();
	private final Map<String, SettingImpl<?>> byId = new LinkedHashMap<>();
	private final Object[] values;
	private final Map<String, ColorMeta> colorMeta = new LinkedHashMap<>();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private final List<SettingSpec<?>> specs;
	private final ConfigRegistryImpl registry;
	private final Path file;
	private int storedSchema;
	private long loadedAt;
	private long lastSaveAt;
	private @Nullable Consumer<String> changeCallback;
	private boolean applyingDisk;

	ConfigImpl(String moduleId, int schemaVersion, List<SettingSpec<?>> specs, ConfigRegistryImpl registry, Path file) {
		this.moduleId = moduleId;
		this.declaredSchema = Math.max(1, schemaVersion);
		this.storedSchema = declaredSchema;
		this.specs = List.copyOf(specs);
		this.registry = registry;
		this.file = file;
		this.values = new Object[specs.size()];

		int index = 0;

		for (SettingSpec<?> spec : specs) {
			if (spec.type() == SettingType.BUTTON || spec.type() == SettingType.LABEL || spec.type() == SettingType.SEPARATOR) {
				index++;
				continue;
			}

			SettingImpl<?> setting = new SettingImpl<>(this, spec, index);
			settings.add(setting);
			byId.put(spec.id(), setting);
			values[index] = copyValue(spec.defaultValue());
			index++;
		}
	}

	// ------------------------------------------------------------------
	// Loading and saving
	// ------------------------------------------------------------------

	void loadInitial() {
		JsonObject json = dev.core.impl.util.Io.readObject(file);

		if (json == null) {
			saveNow();
			return;
		}

		applyJson(json, false, true);
		loadedAt = dev.core.impl.util.Io.modifiedAt(file);
	}

	/**
	 * Applies a file object.
	 *
	 * @param json       the object
	 * @param merge      keep values missing from the file
	 * @param initial    true while loading at startup
	 */
	void applyJson(JsonObject json, boolean merge, boolean initial) {
		applyingDisk = true;

		try {
			int version = json.has("schema") ? json.get("schema").getAsInt() : 1;
			storedSchema = version;
			JsonObject valuesObject = json.has("values") && json.get("values").isJsonObject()
				? json.getAsJsonObject("values")
				: new JsonObject();

			if (version < declaredSchema) {
				Map<String, Object> raw = new LinkedHashMap<>();

				for (Map.Entry<String, JsonElement> entry : valuesObject.entrySet()) {
					raw.put(entry.getKey(), jsonToValue(entry.getValue()));
				}

				ConfigRegistry.Migration migration = registry.migration(moduleId);

				if (migration != null) {
					try {
						migration.migrate(version, declaredSchema, raw);
						LOGGER.info("Migrated config {} from schema {} to {}", moduleId, version, declaredSchema);
					} catch (Throwable throwable) {
						LOGGER.error("Config migration for {} failed", moduleId, throwable);
					}
				} else {
					LOGGER.info("Config {} used schema {}; current schema is {}. Unknown keys are ignored.", moduleId, version, declaredSchema);
				}

				valuesObject = new JsonObject();

				for (Map.Entry<String, Object> entry : raw.entrySet()) {
					valuesObject.add(entry.getKey(), valueToJson(entry.getValue()));
				}
			}

			if (!merge) {
				for (SettingImpl<?> setting : settings) {
					values[setting.index()] = copyValue(setting.spec().defaultValue());
				}
			}

			for (SettingImpl<?> setting : settings) {
				String id = setting.id();

				if (!valuesObject.has(id)) {
					continue;
				}

				try {
					Object value = jsonToValue(valuesObject.get(id));
					Object coerced = coerce(setting.spec(), value);

					if (coerced != null) {
						values[setting.index()] = coerced;
					}
				} catch (RuntimeException exception) {
					LOGGER.warn("Bad value for {}.{}: {}", moduleId, id, exception.getMessage());
				}
			}

			JsonObject meta = json.has("meta") && json.get("meta").isJsonObject() ? json.getAsJsonObject("meta") : new JsonObject();

			for (Map.Entry<String, JsonElement> entry : meta.entrySet()) {
				if (!entry.getValue().isJsonObject()) {
					continue;
				}

				JsonObject color = entry.getValue().getAsJsonObject();
				ColorMeta colorMetaValue = new ColorMeta(
					parseAnimation(color.has("animation") ? color.get("animation").getAsString() : "STATIC"),
					color.has("secondary") ? color.get("secondary").getAsInt() : 0xFFFFFFFF
				);
				colorMeta.put(entry.getKey(), colorMetaValue);
			}
		} finally {
			applyingDisk = false;
		}

		if (!initial) {
			notifyListeners();
			callChangeCallback(null);
		}
	}

	JsonObject toJson() {
		JsonObject root = new JsonObject();
		root.addProperty("schema", declaredSchema);
		root.addProperty("module", moduleId);
		JsonObject valuesObject = new JsonObject();

		synchronized (this) {
			for (SettingImpl<?> setting : settings) {
				valuesObject.add(setting.id(), valueToJson(values[setting.index()]));
			}
		}

		root.add("values", valuesObject);

		if (!colorMeta.isEmpty()) {
			JsonObject meta = new JsonObject();

			for (Map.Entry<String, ColorMeta> entry : colorMeta.entrySet()) {
				JsonObject color = new JsonObject();
				color.addProperty("animation", entry.getValue().animation().name());
				color.addProperty("secondary", entry.getValue().secondary());
				meta.add(entry.getKey(), color);
			}

			root.add("meta", meta);
		}

		return root;
	}

	@Override
	public void save() {
		scheduleSave();
	}

	/** Bypasses the debounce. Called during shutdown and startup. */
	public void saveNow() {
		lastSaveAt = System.currentTimeMillis();
		dev.core.impl.util.Io.writeAsync(file, toJson());
	}

	void scheduleSave() {
		lastSaveAt = System.currentTimeMillis();
		registry.scheduleSave(this);
	}

	@Override
	public void reload() {
		JsonObject json = dev.core.impl.util.Io.readObject(file);

		if (json != null) {
			applyJson(json, false, false);
			loadedAt = dev.core.impl.util.Io.modifiedAt(file);
		}
	}

	Path file() {
		return file;
	}

	long lastSaveAt() {
		return lastSaveAt;
	}

	// ------------------------------------------------------------------
	// Values
	// ------------------------------------------------------------------

	Object valueAt(int index) {
		return values[index];
	}

	boolean setInternal(SettingImpl<?> setting, @Nullable Object value, boolean fromKeybind) {
		Object coerced = coerce(setting.spec(), value);

		if (coerced == null) {
			return false;
		}

		Object previous;

		synchronized (this) {
			previous = values[setting.index()];

			if (Objects.equals(previous, coerced)) {
				return true;
			}

			values[setting.index()] = coerced;
		}

		if (!fromKeybind && setting.type() == SettingType.KEYBIND) {
			CoreLib.keybinds().find(moduleId, setting.id()).ifPresent(bind -> bind.setBind((Bind) coerced));
		}

		Consumer<?> callback = setting.spec().onChange();

		if (callback != null) {
			try {
				((Consumer<Object>) callback).accept(coerced);
			} catch (Throwable throwable) {
				LOGGER.error("onChange failed for {}.{}", moduleId, setting.id(), throwable);
			}
		}

		if (!applyingDisk) {
			notifyListeners();
			callChangeCallback(setting.id());
			scheduleSave();
		}

		return true;
	}

	/** Applies a bind that came from the keybind manager without looping back. */
	public void applyBind(String settingId, Bind bind) {
		SettingImpl<?> setting = byId.get(settingId);

		if (setting != null) {
			setInternal(setting, bind, true);
		}
	}

	public void setOwnerCallback(@Nullable Consumer<String> callback) {
		this.changeCallback = callback;
	}

	private void callChangeCallback(@Nullable String settingId) {
		if (changeCallback != null) {
			try {
				changeCallback.accept(settingId);
			} catch (Throwable throwable) {
				LOGGER.error("Settings change callback failed for {}", moduleId, throwable);
			}
		}
	}

	@Nullable
	private Object coerce(SettingSpec<?> spec, @Nullable Object value) {
		Object input = value == null ? spec.defaultValue() : value;

		try {
			Object result = switch (spec.type()) {
				case TOGGLE -> input instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(input));
				case INT_SLIDER -> {
					int number = input instanceof Number numeric ? numeric.intValue() : Integer.parseInt(String.valueOf(input));
					yield clampInt(number, (int) spec.min(), (int) spec.max(), (int) spec.step());
				}
				case FLOAT_SLIDER -> {
					float number = input instanceof Number numeric ? numeric.floatValue() : Float.parseFloat(String.valueOf(input));
					yield clampFloat(number, spec.min(), spec.max(), spec.step());
				}
				case COLOR -> input instanceof Number numeric ? numeric.intValue() : Colors.parseHex(String.valueOf(input));
				case TEXT -> String.valueOf(input);
				case ENUM -> coerceEnum(spec, input);
				case KEYBIND -> input instanceof Bind bind ? bind : Bind.parse(String.valueOf(input));
				case LIST -> coerceList(input);
				case MULTI_SELECT -> coerceSet(input);
				case BUTTON, LABEL, SEPARATOR -> null;
			};

			if (result == null) {
				return null;
			}

			if (spec.validator() != null) {
				String error = ((dev.core.api.config.Validator<Object>) spec.validator()).validate(result);

				if (error != null) {
					LOGGER.warn("Rejected value for {}.{}: {}", moduleId, spec.id(), error);
					return null;
				}
			}

			return copyValue(result);
		} catch (RuntimeException exception) {
			LOGGER.warn("Could not convert value for {}.{}: {}", moduleId, spec.id(), exception.getMessage());
			return null;
		}
	}

	private static Object coerceEnum(SettingSpec<?> spec, Object input) {
		Class<?> type = spec.valueClass();

		if (type.isInstance(input)) {
			return input;
		}

		String name = String.valueOf(input);

		for (Object constant : type.getEnumConstants()) {
			if (((Enum<?>) constant).name().equalsIgnoreCase(name)) {
				return constant;
			}
		}

		throw new IllegalArgumentException("no constant named " + name);
	}

	private static List<String> coerceList(Object input) {
		if (input instanceof Collection<?> collection) {
			List<String> list = new ArrayList<>(collection.size());

			for (Object element : collection) {
				if (element != null) {
					list.add(String.valueOf(element));
				}
			}

			return List.copyOf(list);
		}

		String text = String.valueOf(input);

		if (text.isBlank()) {
			return List.of();
		}

		List<String> list = new ArrayList<>();

		for (String line : text.split("\\r?\\n|,")) {
			String trimmed = line.trim();

			if (!trimmed.isEmpty()) {
				list.add(trimmed);
			}
		}

		return List.copyOf(list);
	}

	private static Set<String> coerceSet(Object input) {
		if (input instanceof Collection<?> collection) {
			Set<String> set = new LinkedHashSet<>();

			for (Object element : collection) {
				if (element != null) {
					set.add(String.valueOf(element));
				}
			}

			return Set.copyOf(set);
		}

		Set<String> set = new LinkedHashSet<>();

		for (String part : String.valueOf(input).split(",")) {
			String trimmed = part.trim();

			if (!trimmed.isEmpty()) {
				set.add(trimmed);
			}
		}

		return Set.copyOf(set);
	}

	private static int clampInt(int value, int min, int max, int step) {
		int clamped = Math.max(min, Math.min(max, value));

		if (step > 1) {
			clamped = min + Math.round((clamped - min) / (float) step) * step;
			clamped = Math.max(min, Math.min(max, clamped));
		}

		return clamped;
	}

	private static float clampFloat(float value, float min, float max, float step) {
		float clamped = Math.max(min, Math.min(max, value));

		if (step > 0.0F) {
			clamped = min + Math.round((clamped - min) / step) * step;
			clamped = Math.max(min, Math.min(max, clamped));
		}

		return clamped;
	}

	@Nullable
	private static Object copyValue(@Nullable Object value) {
		if (value instanceof List<?> list) {
			return List.copyOf(list);
		}

		if (value instanceof Set<?> set) {
			return Set.copyOf(set);
		}

		return value;
	}

	static Object jsonToValue(@Nullable JsonElement element) {
		if (element == null || element.isJsonNull()) {
			return null;
		}

		if (element.isJsonArray()) {
			JsonArray array = element.getAsJsonArray();
			List<String> list = new ArrayList<>(array.size());

			for (JsonElement child : array) {
				list.add(child.getAsString());
			}

			return list;
		}

		if (element.isJsonObject()) {
			return element.toString();
		}

		JsonPrimitive primitive = element.getAsJsonPrimitive();

		if (primitive.isBoolean()) {
			return primitive.getAsBoolean();
		}

		if (primitive.isNumber()) {
			return primitive.getAsNumber();
		}

		String text = primitive.getAsString();

		if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) {
			return Boolean.parseBoolean(text);
		}

		try {
			return Long.parseLong(text);
		} catch (NumberFormatException ignored) {
			return text;
		}
	}

	private static JsonElement valueToJson(@Nullable Object value) {
		if (value == null) {
			return com.google.gson.JsonNull.INSTANCE;
		}

		if (value instanceof Boolean bool) {
			return new JsonPrimitive(bool);
		}

		if (value instanceof Number number) {
			return new JsonPrimitive(number);
		}

		if (value instanceof Enum<?> constant) {
			return new JsonPrimitive(constant.name());
		}

		if (value instanceof Bind bind) {
			return new JsonPrimitive(bind.serialized());
		}

		if (value instanceof Collection<?> collection) {
			JsonArray array = new JsonArray();

			for (Object element : collection) {
				array.add(String.valueOf(element));
			}

			return array;
		}

		return new JsonPrimitive(String.valueOf(value));
	}

	private static Animation parseAnimation(String value) {
		try {
			return Animation.valueOf(value);
		} catch (RuntimeException exception) {
			return Animation.STATIC;
		}
	}

	// ------------------------------------------------------------------
	// Public Config API
	// ------------------------------------------------------------------

	@Override
	public String moduleId() {
		return moduleId;
	}

	@Override
	public int schemaVersion() {
		return declaredSchema;
	}

	@Override
	public BooleanValue bool(String id) {
		SettingImpl<?> setting = typed(id, SettingType.TOGGLE);
		return new BooleanValue() {
			@Override
			public String id() {
				return id;
			}

			@Override
			public boolean get() {
				return (Boolean) values[setting.index()];
			}

			@Override
			public void set(boolean value) {
				setInternal(setting, value, false);
			}
		};
	}

	@Override
	public IntValue integer(String id) {
		SettingImpl<?> setting = typed(id, SettingType.INT_SLIDER);
		return new IntValue() {
			@Override
			public String id() {
				return id;
			}

			@Override
			public int get() {
				return (Integer) values[setting.index()];
			}

			@Override
			public void set(int value) {
				setInternal(setting, value, false);
			}
		};
	}

	@Override
	public FloatValue number(String id) {
		SettingImpl<?> setting = typed(id, SettingType.FLOAT_SLIDER);
		return new FloatValue() {
			@Override
			public String id() {
				return id;
			}

			@Override
			public float get() {
				return (Float) values[setting.index()];
			}

			@Override
			public void set(float value) {
				setInternal(setting, value, false);
			}
		};
	}

	@Override
	public ColorValue color(String id) {
		SettingImpl<?> setting = typed(id, SettingType.COLOR);
		return new ColorValue() {
			@Override
			public String id() {
				return id;
			}

			@Override
			public int get() {
				return (Integer) values[setting.index()];
			}

			@Override
			public void set(int argb) {
				setInternal(setting, argb, false);
			}

			@Override
			public int animated(float seconds) {
				ColorMeta meta = colorMeta.getOrDefault(id, ColorMeta.DEFAULT);
				int base = get();

				return switch (meta.animation()) {
					case STATIC -> base;
					case RAINBOW -> Colors.hsv(seconds * 40.0F, 0.65F, 1.0F, Colors.a(base));
					case GRADIENT -> Colors.lerp(base, meta.secondary(), (float) ((Math.sin(seconds * 1.5F) + 1.0) * 0.5));
				};
			}

			@Override
			public Animation animation() {
				return colorMeta.getOrDefault(id, ColorMeta.DEFAULT).animation();
			}

			@Override
			public int secondary() {
				return colorMeta.getOrDefault(id, ColorMeta.DEFAULT).secondary();
			}

			@Override
			public void setAnimation(Animation animation, int secondaryArgb) {
				colorMeta.put(id, new ColorMeta(animation == null ? Animation.STATIC : animation, secondaryArgb));
				callChangeCallback(id);
				scheduleSave();
			}
		};
	}

	@Override
	public StringValue string(String id) {
		SettingImpl<?> setting = typed(id, SettingType.TEXT);
		return new StringValue() {
			@Override
			public String id() {
				return id;
			}

			@Override
			public String get() {
				return (String) values[setting.index()];
			}

			@Override
			public void set(String value) {
				setInternal(setting, value, false);
			}
		};
	}

	@Override
	public <E extends Enum<E>> EnumValue<E> enumValue(String id, Class<E> enumClass) {
		SettingImpl<?> setting = typed(id, SettingType.ENUM);

		if (!enumClass.isAssignableFrom(setting.spec().valueClass())) {
			throw new IllegalArgumentException(id + " is not an enum of " + enumClass.getName());
		}

		return new EnumValue<>() {
			@Override
			public String id() {
				return id;
			}

			@Override
			public E get() {
				return enumClass.cast(values[setting.index()]);
			}

			@Override
			public void set(E value) {
				setInternal(setting, value, false);
			}

			@Override
			public List<E> constants() {
				return List.of(enumClass.getEnumConstants());
			}
		};
	}

	@Override
	public BindValue bind(String id) {
		SettingImpl<?> setting = typed(id, SettingType.KEYBIND);
		return new BindValue() {
			@Override
			public String id() {
				return id;
			}

			@Override
			public Bind get() {
				return (Bind) values[setting.index()];
			}

			@Override
			public void set(Bind value) {
				setInternal(setting, value, false);
			}
		};
	}

	@Override
	public ListValue list(String id) {
		SettingImpl<?> setting = typed(id, SettingType.LIST);
		return new ListValue() {
			@Override
			public String id() {
				return id;
			}

			@Override
			@SuppressWarnings("unchecked")
			public List<String> get() {
				return (List<String>) values[setting.index()];
			}

			@Override
			public void set(List<String> value) {
				setInternal(setting, value, false);
			}

			@Override
			public void add(String value) {
				if (value == null || value.isBlank()) {
					return;
				}

				List<String> current = get();

				if (current.contains(value)) {
					return;
				}

				List<String> next = new ArrayList<>(current);
				next.add(value);
				set(next);
			}

			@Override
			public void remove(String value) {
				List<String> next = new ArrayList<>(get());
				next.remove(value);
				set(next);
			}
		};
	}

	@Override
	public MultiSelectValue multiSelect(String id) {
		SettingImpl<?> setting = typed(id, SettingType.MULTI_SELECT);
		return new MultiSelectValue() {
			@Override
			public String id() {
				return id;
			}

			@Override
			@SuppressWarnings("unchecked")
			public Set<String> get() {
				return (Set<String>) values[setting.index()];
			}

			@Override
			public void set(Set<String> value) {
				setInternal(setting, value, false);
			}

			@Override
			public boolean has(String option) {
				return get().contains(option);
			}

			@Override
			public void toggle(String option) {
				Set<String> next = new LinkedHashSet<>(get());

				if (!next.remove(option)) {
					next.add(option);
				}

				set(Set.copyOf(next));
			}

			@Override
			public List<String> options() {
				return setting.spec().options();
			}
		};
	}

	@Override
	public boolean getBoolean(String id) {
		return (Boolean) values[byIdChecked(id, SettingType.TOGGLE).index()];
	}

	@Override
	public int getInt(String id) {
		return (Integer) values[byIdChecked(id, SettingType.INT_SLIDER).index()];
	}

	@Override
	public float getFloat(String id) {
		return (Float) values[byIdChecked(id, SettingType.FLOAT_SLIDER).index()];
	}

	@Override
	public String getString(String id) {
		return (String) values[byIdChecked(id, SettingType.TEXT).index()];
	}

	@Override
	public int getColor(String id) {
		return (Integer) values[byIdChecked(id, SettingType.COLOR).index()];
	}

	@Override
	public List<Setting<?>> settings() {
		return new ArrayList<>(settings);
	}

	@Override
	public List<SettingSpec<?>> rows() {
		return specs;
	}

	@Override
	@Nullable
	public Setting<?> setting(String id) {
		return byId.get(id);
	}

	@Override
	public Setting<?> require(String id) {
		return byIdChecked(id, null);
	}

	@Override
	public boolean has(String id) {
		return byId.containsKey(id);
	}

	@Override
	public boolean set(String id, @Nullable Object value) {
		SettingImpl<?> setting = byId.get(id);
		return setting != null && setInternal(setting, value, false);
	}

	@Override
	@Nullable
	public Object get(String id) {
		SettingImpl<?> setting = byId.get(id);
		return setting == null ? null : copyValue(values[setting.index()]);
	}

	@Override
	public boolean reset(String id) {
		SettingImpl<?> setting = byId.get(id);
		return setting != null && setInternal(setting, setting.spec().defaultValue(), false);
	}

	@Override
	public void resetAll() {
		for (SettingImpl<?> setting : settings) {
			setInternal(setting, setting.spec().defaultValue(), false);
		}

		colorMeta.clear();
	}

	@Override
	public void addChangeListener(Runnable listener) {
		listeners.add(Objects.requireNonNull(listener));
	}

	@Override
	public void removeChangeListener(Runnable listener) {
		listeners.remove(listener);
	}

	@Override
	public Map<String, Object> snapshot() {
		Map<String, Object> map = new LinkedHashMap<>();

		synchronized (this) {
			for (SettingImpl<?> setting : settings) {
				map.put(setting.id(), copyValue(values[setting.index()]));
			}
		}

		return map;
	}

	@Override
	public void apply(Map<String, Object> valuesToApply) {
		for (Map.Entry<String, Object> entry : valuesToApply.entrySet()) {
			set(entry.getKey(), entry.getValue());
		}
	}

	@Override
	public String exportJson() {
		return toJson().toString();
	}

	@Override
	public void importJson(String json, boolean merge) {
		try {
			com.google.gson.JsonElement element = com.google.gson.JsonParser.parseString(json);

			if (element.isJsonObject()) {
				applyJson(element.getAsJsonObject(), merge, false);
				scheduleSave();
			}
		} catch (RuntimeException exception) {
			LOGGER.warn("Invalid config JSON for {}", moduleId, exception);
		}
	}

	@Override
	public int count() {
		return settings.size();
	}

	@Override
	public int listenerCount() {
		return listeners.size();
	}

	private void notifyListeners() {
		for (Runnable listener : listeners) {
			try {
				listener.run();
			} catch (Throwable throwable) {
				LOGGER.error("Config listener failed for {}", moduleId, throwable);
			}
		}
	}

	private SettingImpl<?> typed(String id, SettingType type) {
		SettingImpl<?> setting = byId.get(id);

		if (setting == null) {
			throw new IllegalArgumentException("No setting '" + id + "' in module " + moduleId);
		}

		if (type != null && setting.type() != type) {
			throw new IllegalArgumentException("Setting '" + id + "' in " + moduleId + " is " + setting.type() + ", not " + type);
		}

		return setting;
	}

	private SettingImpl<?> byIdChecked(String id, @Nullable SettingType type) {
		SettingImpl<?> setting = byId.get(id);

		if (setting == null) {
			throw new IllegalArgumentException("No setting '" + id + "' in module " + moduleId);
		}

		if (type != null && setting.type() != type) {
			throw new IllegalArgumentException("Setting '" + id + "' is not a " + type);
		}

		return setting;
	}

	/** @return the settings as implementation objects */
	List<SettingImpl<?>> settingsImpl() {
		return settings;
	}

	/** Marks this config as freshly loaded from disk. */
	void markLoaded() {
		loadedAt = dev.core.impl.util.Io.modifiedAt(file);
	}

	/** @return the time the file was last loaded */
	long loadedAt() {
		return loadedAt;
	}

	private record ColorMeta(Animation animation, int secondary) {
		private static final ColorMeta DEFAULT = new ColorMeta(Animation.STATIC, 0xFFFFFFFF);
	}
}
