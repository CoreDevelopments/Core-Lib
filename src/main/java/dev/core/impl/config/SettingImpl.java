package dev.core.impl.config;

import dev.core.api.config.Config;
import dev.core.api.config.Setting;
import dev.core.api.config.SettingSpec;

/** A setting bound to a slot in its config value array. */
final class SettingImpl<T> implements Setting<T> {
	private final ConfigImpl config;
	private final SettingSpec<T> spec;
	private final int index;

	SettingImpl(ConfigImpl config, SettingSpec<T> spec, int index) {
		this.config = config;
		this.spec = spec;
		this.index = index;
	}

	@Override
	public SettingSpec<T> spec() {
		return spec;
	}

	@Override
	public Config config() {
		return config;
	}

	@Override
	@SuppressWarnings("unchecked")
	public T value() {
		return (T) config.valueAt(index);
	}

	@Override
	public boolean setValue(T value) {
		return config.setInternal(this, value, false);
	}

	@Override
	public void reset() {
		config.setInternal(this, spec.defaultValue(), false);
	}

	@Override
	public boolean isVisible() {
		return spec.visible() == null || spec.visible().test(config);
	}

	int index() {
		return index;
	}
}
