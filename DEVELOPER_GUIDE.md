# Core Lib Developer Guide

Core Lib is a client-side API library and hub for Minecraft **1.21.11** (Fabric, Java 21, Mojang mappings). Core
Lib ships **no built-in modules**. A separate add-on mod for the same Minecraft version adds Core Lib as a
dependency and registers its modules through the `corelib` entrypoint. Core Lib then gives each module a card in
**All Mods**, an auto-generated settings screen, config persistence, keybinds, profiles, HUD placement,
notifications, crash isolation, teams and the social manager.

Everything you compile against lives in `dev.core.api`. The implementation is in `dev.core.impl` and is not part of
the public API.

| Fact | Value |
| --- | --- |
| Mod id | `core-lib` (mod version `1.2.0`) |
| Environment | `client` only |
| Minecraft | 1.21.11 |
| Java | 21 or newer (Gradle itself needs JDK 25 because of Loom 1.19) |
| API version | `CoreLib.API_VERSION = 1`, `CoreLib.API_VERSION_STRING = "1.0.0"` |
| Config folder | `config/corelib/` (inside the game directory) |
| Entrypoint for modules | `corelib` -> `dev.core.api.module.CoreLibEntrypoint` |
| Mod Menu | optional; each mod that registers a module through a `corelib` entrypoint gets its own **Config** button |

Core Lib ships no example features. Every feature you see in Core Lib comes from a separate mod that registers a
module through the `corelib` entrypoint. This guide shows the complete add-on setup; [`src/AI_PROMPT.md`](src/AI_PROMPT.md)
has the same steps as a prompt for an AI coding tool.

---

## Start here: the simple version

Core Lib is a menu and settings library for Minecraft mods. It has no features of its own. Other mods bring their
features and settings to it.

### How to connect your mod to Core Lib

Do these four steps in your mod.

**Step 1. Add Core Lib to your build.** Put the Core Lib jar in your project's `libs/` folder and add this line to
`build.gradle`:

```groovy
modImplementation files("libs/core-lib-1.2.0.jar")
```

**Step 2. Ask for Core Lib in `fabric.mod.json`.** Set `environment` to `client` and add `core-lib` to `depends`:

```json
"environment": "client",
"depends": {
  "core-lib": ">=1.2.0 <2.0.0"
}
```

**Step 3. Add the `corelib` entrypoint in `fabric.mod.json`.** This is the code that lets Core Lib find your mod:

```json
"entrypoints": {
  "corelib": [ "com.example.mymod.MyEntrypoint" ]
}
```

**Step 4. Register a module from that entrypoint.** The entrypoint is a small class that implements
`CoreLibEntrypoint`:

```java
public final class MyEntrypoint implements CoreLibEntrypoint {
    @Override
    public void register(ModuleRegistry registry) {
        registry.register(new MyModule());
    }
}
```

`MyModule` extends `AbstractModule`. Its `configure(ConfigBuilder builder)` method lists the settings:

```java
public final class MyModule extends AbstractModule {
    public MyModule() {
        super(ModuleDescriptor.of("mymod_feature", "My Feature").build());
    }

    @Override
    protected void configure(ConfigBuilder builder) {
        builder.category("General")
            .toggle("show_message", true)
            .slider("scale", 1.0, 0.5, 2.0);
    }
}
```

Start the game. **My Feature** now has a card in **All Mods** and a settings page. When Mod Menu is installed, My
Mod also gets its own **Config** button there: it opens the shared Core Lib panel on your mod's first module page,
and the **All Mods** pill and the module arrows reach your other modules. Core Lib's own Mod Menu button opens
**All Mods**.

### Which mods can be configured in Core Lib?

Only mods that register a module with Core Lib. The normal way is steps 3 and 4: Core Lib looks for the `corelib`
entrypoint in each installed mod, calls it and asks it for modules. A mod can also call
`CoreLib.register(new MyModule())` from its own client initializer. Core Lib then lists, shows and saves each
module.

- A mod that does **neither** is never read. It does not show in **All Mods**, even when it depends on Core Lib.
- A mod that **registers no module** adds nothing. Core Lib stays at `0 modules` and shows
  "No modules registered".
- Each module has an **id** (for example `mymod_feature`). The id is the key for the card, the settings page, the
  config file `config/corelib/<module_id>.json`, profiles and `CoreLib.isEnabled("mymod_feature")`. Two modules
  cannot use the same id: Core Lib rejects and logs the second one.
- For a module that extends `AbstractModule`, only the settings listed in `configure(ConfigBuilder)` exist. Each
  setting has an **id** (for example `show_message`). Core Lib shows the setting and keeps its value under that
  id. A setting that is not in the builder is never shown or saved. Setting ids cannot start with `__` (Core Lib
  uses those for buttons, labels and separators), and two settings in one module cannot have the same id.

There is no other key, code or allow list. A mod is configurable in Core Lib only when it registers a module:
with the `corelib` entrypoint or with `CoreLib.register(...)`.

---

## 1. Add Core Lib as a Gradle dependency

Your mod needs the same base setup as this repository: `net.fabricmc.fabric-loom-remap`, Minecraft 1.21.11, official
Mojang mappings, Fabric API and Java 21. Then pick one of the options below. Steps 3 and 4 in the short version
above are expanded in [section 2](#2-register-a-module).

### Option A: jar in `libs/`

Build Core Lib (`./gradlew build`) and copy `build/libs/core-lib-1.2.0.jar` into your project's `libs/` folder. The
UI libraries (Dear ImGui via imgui-java 1.90.0 and the Poppins fonts) are already bundled inside that jar; your mod
does not need to add them as mod dependencies. Dev runs need the `runtimeOnly` lines in
[Dev runs need the ImGui runtime jars](#dev-runs-need-the-imgui-runtime-jars).

```groovy
repositories {
    mavenCentral()
}

dependencies {
    minecraft "com.mojang:minecraft:${project.minecraft_version}"
    mappings loom.officialMojangMappings()
    modImplementation "net.fabricmc:fabric-loader:${project.loader_version}"
    modImplementation "net.fabricmc.fabric-api:fabric-api:${project.fabric_api_version}"

    // Compiles against Core Lib and puts it on the dev runtime classpath.
    modImplementation files("libs/core-lib-1.2.0.jar")
}
```

For players you ship your mod without that jar, and they install Core Lib in `mods/` (or you bundle it, see
[Jar-in-Jar](#jar-in-jar-bundling)).

### Option B: Maven (local or remote)

If you publish Core Lib with `./gradlew publishToMavenLocal` (or to your own repository), depend on the coordinates:

```groovy
repositories {
    mavenLocal()      // or your repository URL
    mavenCentral()
}

dependencies {
    modImplementation "dev.core:core-lib:${project.corelib_version}"
}
```

### Option C: Loom subproject in the same Gradle build

Use this when Core Lib and your mod are subprojects of the same Gradle build. A Loom project's normal outputs are
remapped to intermediary; the `namedElements` configuration contains the un-remapped (Mojang mappings) classes and
resources:

```groovy
// settings.gradle
include 'core-lib'   // only if Core Lib is a subproject of your build

// your-mod/build.gradle
dependencies {
    implementation project(path: ':core-lib', configuration: 'namedElements')
}
```

The `namedElements` line goes in your mod's `build.gradle`.

You do not need to publish Core Lib to GitHub or Modrinth for your own mods on this computer: Option A reads the
local jar, and Option B reads the local Maven folder after `publishToMavenLocal`. Publishing is only needed to share
Core Lib with other people (GitHub releases or Modrinth for players; a Maven repository such as Modrinth's Maven or
your own for other developers).

### Dev runs need the ImGui runtime jars

Loom's dev runtime (`./gradlew runClient`) does not load the jars nested inside Core Lib, so the game crashes at
startup with `NoClassDefFoundError: imgui/glfw/ImGuiImplGlfw` unless the ImGui jars are also on the dev runtime
classpath. Keep `mavenCentral()` in `repositories` and add these lines to `build.gradle` dependencies (and
`imgui_version=1.90.0` to `gradle.properties`):

```groovy
runtimeOnly "io.github.spair:imgui-java-binding:${imgui_version}"
runtimeOnly("io.github.spair:imgui-java-lwjgl3:${imgui_version}") {
    exclude group: "org.lwjgl"
    exclude group: "org.lwjgl.lwjgl"
}
runtimeOnly "io.github.spair:imgui-java-natives-windows:${imgui_version}"
runtimeOnly "io.github.spair:imgui-java-natives-linux:${imgui_version}"
runtimeOnly "io.github.spair:imgui-java-natives-macos:${imgui_version}"
```

These are runtime-only dev dependencies: do not declare them as mod dependencies, do not add them to
`fabric.mod.json`, and do not bundle them in your jar. The release Core Lib jar already carries them as Jar-in-Jar
for the normal game.

### Declare the dependency in `fabric.mod.json`

Your mod must declare that Core Lib has to be present:

```json
{
  "depends": {
    "fabricloader": ">=0.20.1",
    "minecraft": "~1.21.11",
    "java": ">=21",
    "fabric-api": "*",
    "core-lib": ">=1.2.0 <2.0.0"
  }
}
```

Use `">=1.2.0 <2.0.0"` to state that your add-on was built against Core Lib 1.2.x and API 1. Core Lib keeps a semantic version:
breaking API changes bump the major version and `CoreLib.API_VERSION`.

### Jar-in-Jar bundling

To ship Core Lib inside your own jar, add it to Loom's `include` configuration as well as a normal mod dependency:

```groovy
dependencies {
    modImplementation "dev.core:core-lib:1.2.0"
    include "dev.core:core-lib:1.2.0"          // nests the jar in META-INF/jars and adds it to fabric.mod.json "jars"
}
```

`include` is not transitive: it only bundles the exact jars you list. Loom populates the `jars` array in your
`fabric.mod.json` automatically, so do not edit it by hand.

`include files("libs/core-lib-1.2.0.jar")` does not work in Loom 1.19: the `processIncludeJars` task fails with
"not a module component". To bundle Core Lib, run `./gradlew publishToMavenLocal` in the Core Lib project and use
the Maven notation above (`mavenLocal()` plus `modImplementation "dev.core:core-lib:1.2.0"` and
`include "dev.core:core-lib:1.2.0"`). The output jar then contains `META-INF/jars/core-lib-1.2.0.jar` and a `jars`
entry in `fabric.mod.json`.

### Avoiding duplicate versions

Fabric Loader treats two jars with the same mod id (`core-lib`) as the same mod. When several copies are present
(for example your nested copy plus a newer `core-lib-1.2.0.jar` in `mods/`), Loader 0.12+ considers all candidates
and picks the newest version that satisfies every dependency range. That means:

- **Do not relocate or rename the `core-lib` package.** `dev.core.api` must stay `dev.core.api`.
- **Never bundle two different Core Lib versions from two of your mods on purpose.** One nested copy plus a newer
  copy in `mods/` is fine: the newer one wins.
- If you bundle Core Lib, compile against the same version you bundle and keep `"core-lib": ">=1.2.0 <2.0.0"` in
  `depends`. A player with a newer 1.x in `mods/` then upgrades every bundled copy at once.
- When in doubt, do not bundle: either all of your mods rely on the player installing Core Lib, or every mod bundles
  the same version.
- To check what actually loaded, read the `Core Lib ready: ...` log line at startup, then look at All Mods. With no
  add-on modules installed, Core Lib logs `0 modules` and shows "No modules registered".

---

## 2. Register a module

Core Lib cannot see your mod by itself. Your mod must register each module with Core Lib. The `corelib` entrypoint
shown here is the normal way (see [Start here](#start-here-the-simple-version)). Only registered modules appear in
**All Mods** and get a settings page.

### 2.1 The `corelib` entrypoint

Add the entrypoint to your `fabric.mod.json`:

```json
{
  "entrypoints": {
    "corelib": [
      "com.example.mymod.MyModEntrypoint"
    ]
  }
}
```

Then implement `CoreLibEntrypoint`:

```java
package com.example.mymod;

import dev.core.api.module.CoreLibEntrypoint;
import dev.core.api.module.ModuleRegistry;

public final class MyModEntrypoint implements CoreLibEntrypoint {
    @Override
    public void register(ModuleRegistry registry) {
        registry.register(new MyModule());
        // register every module of your mod here
    }
}
```

Core Lib calls every `corelib` entrypoint once on client start, in mod load order, after its own services are
ready. Entry points are isolated: if yours throws, the error is logged and the other mods still register. Core Lib
also records the Fabric mod id of the entrypoint that registered each module: `CoreLib.modules().owner("my_feature")`
returns it. Mod Menu uses this to give every mod that registers at least one module through the entrypoint its own
**Config** button, which opens the shared panel on that mod's first module page. Modules registered from code with
`CoreLib.register(...)` still appear in Core Lib but do not add a Mod Menu button.

A mod that does not declare a `corelib` entrypoint, or declares it but registers no module, does not appear in
Core Lib. Core Lib does not scan other mods and does not read their own config files.

You can also register from your own client initializer with `CoreLib.register(new MyModule())`. Calls made
before Core Lib is ready are queued and registered by `CoreLib.install(...)`. Prefer the entrypoint: load order is
deterministic and you do not need to depend on Core Lib's initializer order.

### 2.2 The module class

Extend `AbstractModule` (or implement `Module` directly) and describe it with `ModuleDescriptor`:

```java
package com.example.mymod;

import dev.core.api.config.ConfigBuilder;
import dev.core.api.module.AbstractModule;
import dev.core.api.module.ModuleCategory;
import dev.core.api.module.ModuleDescriptor;

public final class MyModule extends AbstractModule {
    public MyModule() {
        super(ModuleDescriptor.of("my_feature", "My Feature")
            .description("Short line shown on the All Mods card") // one line, shown on the card
            .version("1.0.0")
            .author("You")
            .category(ModuleCategory.UTILITY)              // optional metadata; not shown on cards
            .iconItem("minecraft:compass")                // or .iconTexture("mymod:textures/gui/icon.png")
            .enabledByDefault(true)
            .requiresReload(false)                         // true if a toggle needs a resource reload
            // .requires("other_module")                   // other module ids that must be enabled first
            .build());
    }

    @Override
    protected void configure(ConfigBuilder builder) {
        // see section 3
    }
}
```

Module ids must match `[a-z0-9_]+` and are unique across all add-on mods. Registering a second module with the same
id is rejected and logged, so two mods cannot silently overwrite each other. Start ids with your mod id, for example
`mymod_feature`. The module id also names the config file, `config/corelib/<module_id>.json`.

### 2.3 Lifecycle callbacks

All callbacks are optional. Core Lib wraps each call in a per-module guard: an exception is logged with the module
id, shown as an error toast, saved in the module status and (by default) the module is disabled automatically so the
game keeps running. The card then shows a red **Error** badge with the crash message.

| Callback | When it runs |
| --- | --- |
| `onEnable()` | Immediately after the module is toggled on, and on startup for enabled modules |
| `onDisable()` | Immediately after the module is toggled off, and on client shutdown |
| `onTick()` | Every client tick while enabled (20 per second) |
| `onHudRender(GuiGraphics graphics, DeltaTracker delta)` | Every frame after the vanilla HUD, while enabled and in a world |
| `onWorldJoin(ClientLevel level)` | When the local player joins a world |
| `onWorldLeave()` | When the local player leaves a world |
| `onSettingsChanged()` | After any setting of this module changes in the UI, from a profile, from a command or from disk |

The enabled state persists in `config/corelib/modules.json` (booleans per module id). Toggling fires
`CoreLib.events().moduleToggled()`, a `ModuleToggledEvent` with `(Module module, boolean enabled)`.

If `requiresReload(true)` is declared, toggling the module sets a **Reload needed** badge on the card. The badge is
clickable and runs a resource reload; `CoreLibScreen.reloadResources()` or `/corelib reload` do the same.

If `requires("other_module")` is declared, enabling this module while the other one is disabled fails and shows a
toast that names the missing module. Module dependencies do not need to come from the same mod.

To open the settings screen of a module from code, call `CoreLib.openSettings("my_feature")`.

---

## 3. Declare settings and read them quickly

A module that extends `AbstractModule` has only the settings declared in `configure(ConfigBuilder)`. A config built
by hand with `ConfigBuilder.create("module_id")...build()` works the same way. Each setting has an id. Core Lib
shows one row for each setting and stores its value under that id in the module's config file.

### 3.1 The builder

```java
@Override
protected void configure(ConfigBuilder builder) {
    builder.schemaVersion(1)
        .category("General")
        .toggle("enabled_in_gui", true)
            .description("Show the feature in inventory screens as well as in the world.")
            .onChange(this::onSettingsChanged)
        .slider("strength", 1.0, 0.0, 2.0, 0.05, "x")
            .description("Strength of the example effect.")
            .validator(value -> value >= 0.0F ? null : "Strength must be 0 or more.")
        .color("primary", 0xFF66D9FF)
            .description("Main glint color.")
        .enumValue("mode", Mode.SIMPLE)
            .description("How the feature behaves.")
        .text("preset_name", "Aurora")
            .description("Name shown in the HUD line.")
            .validator(value -> value.length() <= 32 ? null : "Use at most 32 characters.")
        .multiSelect("surfaces", List.of("Items", "Armor", "Blocks"), "Items")
        .list("favorite_items", "minecraft:diamond_sword", "minecraft:diamond_pickaxe")
        .keybind("cycle_mode", GLFW.GLFW_KEY_G)
            .description("Cycles the feature mode.")
            .activation(Keybind.Activation.PRESS)
            .context(Keybind.Context.IN_GAME)
        .group("Advanced")
        .toggle("rainbow", false)
        .slider("speed", 1.0, 0.25, 3.0, 0.05, "x")
            .showIf("rainbow", true)                 // only visible while rainbow is true
        .button("Clear favorites", () -> { /* runs on the client thread */ })
        .separator()
        .label("Some helper text")
        .category("About")
        .label("A second category");
}
```

`build()` is called for you by `AbstractModule.config()` the first time it is needed. Core Lib creates the config,
loads `config/corelib/<module_id>.json` and registers its keybinds. If you want to build a config yourself, call
`ConfigBuilder.create("module_id")...build()`.

### 3.2 Setting types

| Builder call | Value type | Stored as | UI |
| --- | --- | --- | --- |
| `toggle(id, bool)` | `Boolean` | JSON boolean | Switch |
| `intSlider(id, def, min, max[, step])` | `Integer` | JSON number | Slider with step and optional unit |
| `slider(id, def, min, max[, step, unit])` | `Float` | JSON number | Slider |
| `color(id, argb)` | `Integer` (ARGB) | JSON number + `meta` animation | Swatch; right-click drops the color editor down inside the row (alpha, hex input, rainbow and gradient modes) |
| `enumValue(id, Enum.VALUE)` | enum | JSON string (constant name) | Dropdown |
| `text(id, def)` | `String` | JSON string | Text field |
| `keybind(id, GLFW_KEY_*)` or `keybind(id, Bind)` | `Bind` | JSON string (`"K:71:0"`, `"M:0:2"`, `"U"`), plus the keybind manager | Capture button |
| `multiSelect(id, options, defaults...)` | `Set<String>` | JSON array | Checklist popup |
| `list(id, defaults...)` | `List<String>` | JSON array | List popup with add field and remove buttons |
| `button(label, Runnable)` | not stored | - | Button |
| `label(text)` | not stored | - | Text line |
| `separator()` | not stored | - | Horizontal line |

`category(name)` starts a new section panel; `group(name)` starts a sub-group inside the current category. The
`button`, `label` and `separator` rows are drawn in the current category.

Per-setting options:

- `title(text)` sets the display name. The default name comes from the setting id. (`label(text)` adds a label row.)
- `description(text)` tooltip shown on hover.
- `validator(Validator<T>)` returns **an error message or `null`** when valid. Invalid values are rejected and the
  error is shown; the default value is always accepted.
- `onChange(Consumer<T>)` or `onChange(Runnable)` runs on the client thread after the value changes.
- `showIf(otherSettingId, expectedValue)` or `showIf(Predicate<Config>)` conditional visibility. Hidden settings keep
  their stored value.
- `step(value)` and `unit(text)` for float sliders.
- `activation(Keybind.Activation)` and `context(Keybind.Context)` for keybinds.
- `restartRequired()` and `reloadRequired()` show a hint on the row and mark the module as needing a reload/restart.
- Every setting has a reset-to-default button in its row popup. **Reset module**, **Reset all** and
  **Export all settings** are in the settings screen footer and the module settings footer.

### 3.3 Fast reads with cached handles

The string getters (`getBoolean`, `getFloat`, ...) are convenient for setup. For hot paths, take a typed handle once
and keep it in a field. A handle stores an array slot, so reading it does no map lookup and allocates nothing:

```java
private final Config.FloatValue strength;
private final Config.ColorValue primary;
private final Config.EnumValue<Mode> mode;
private final Config.BooleanValue rainbow;

public MyModule() {
    super(/* descriptor */);
    Config config = config();                 // builds and loads the config once
    this.strength = config.number("strength");
    this.primary = config.color("primary");
    this.mode = config.enumValue("mode", Mode.class);
    this.rainbow = config.bool("rainbow");
}

// Called every frame by your renderer. No allocations, no lookups.
public int featureColor(float seconds) {
    return rainbow.get() ? primary.animated(seconds) : primary.get();
}
```

Available handles on `Config`: `bool(id)`, `integer(id)`, `number(id)`, `color(id)`, `string(id)`,
`enumValue(id, Class)`, `bind(id)`, `list(id)`, `multiSelect(id)`.

`ColorValue.animated(seconds)` returns the base color, a rainbow hue cycle or a blend to the secondary color,
depending on what the player picked in the color picker.

Do not create handles before Core Lib is installed (for example in a static initializer). Create them in the module
constructor, which runs from your `corelib` entrypoint.

### 3.4 Persistence, schema versioning and live reload

Each module gets `config/corelib/<module_id>.json`:

```json
{
  "schema": 1,
  "module": "my_feature",
  "values": {
    "enabled_in_gui": true,
    "strength": 1.0,
    "primary": -10036481,
    "mode": "SIMPLE",
    "surfaces": ["Items"]
  },
  "meta": {
    "primary": { "animation": "STATIC", "secondary": -1 }
  }
}
```

- Saves are debounced (about 400 ms) and run on a background IO thread; a toggle never blocks the client thread.
- Files are read on startup. If a file is edited by hand, Core Lib notices the change within about one second
  (`pollFileChanges` runs every 20 ticks), applies valid values, runs `onChange` and `onSettingsChanged`, and keeps
  the current value for anything that fails validation or parsing.
- Unknown keys in old or imported JSON are ignored; a later save writes only the settings that exist in the builder.
- `schemaVersion(n)` is written to the file. When the stored schema is older than the declared one, Core Lib calls
  the migration hook registered for that module before applying the values:

```java
CoreLib.configs().registerMigration("my_feature", (fromVersion, toVersion, values) -> {
    if (fromVersion < 2) {
        Object old = values.remove("old_speed");
        if (old instanceof Number number) {
            values.put("speed", number.floatValue());
        }
        values.putIfAbsent("mode", "SIMPLE");
    }
});
```

  Register the migration early (in your client initializer or at the top of your `corelib` entrypoint) so it is in
  place before the config is loaded. Values in the map are typed Java objects (Boolean, Float/Integer, String, List,
  Set, `Bind`), not raw JSON.

Other useful calls: `config.get(id)`, `config.set(id, value)`, `config.snapshot()`, `config.apply(map)`,
`config.exportJson()`, `config.importJson(json, merge)`, `config.reset(id)`, `config.resetAll()`,
`config.save()`, `config.reload()`, `config.addChangeListener(runnable)`.

---

## 4. Guard mixins with `CoreLib.isEnabled(...)`

Core Lib itself ships **no modules and no gameplay mixins**. That is deliberate: it is why Core Lib cannot conflict
with Sodium, Iris, Embeddium or Mod Menu render code. Its only three client mixins belong to the Dear ImGui overlay
(`GameRendererMixin` draws the overlay after the frame, `TitleScreenMixin` warms it when the title screen opens
and `MinecraftMixin` releases it when the game closes). Your mod
does the patching; Core Lib tells it whether the feature is on.

`CoreLib.isEnabled("my_feature")` is the switch that turns your feature off for real. It returns `false` before
Core Lib is ready, for unknown ids, for disabled modules and for modules that have an error (crashed, auto-disabled
or missing a dependency). It is a volatile boolean array read plus a small map lookup of interned ids: **no
allocation, no locks, safe on the render thread and on worker threads**.

```java
import dev.core.api.CoreLib;
import dev.core.api.module.ModuleGuard;

@Mixin(ItemRenderer.class)
public abstract class FeatureGuardMixin {
    @Inject(method = "renderFeature", at = @At("HEAD"), cancellable = true)
    private void corelib$skipFeature(CallbackInfo ci) {
        if (ModuleGuard.off("my_feature")) {   // same as !CoreLib.isEnabled("my_feature")
            ci.cancel();
        }
    }
}
```

`ModuleGuard` has `on(id)`, `off(id)` and `runIfEnabled(id, Runnable)`. The direct `CoreLib.isEnabled(id)` call is
equally cheap and reads better inside larger conditions.

Rules of thumb:

- Check the guard as early as possible and return or cancel. Do not run your logic and discard the result.
- In a `@Redirect` or `@ModifyVariable` use `ModuleGuard.on(id)` around the alternate value so vanilla behaviour is
  untouched while the module is off.
- When a module needs a resource reload (for example it swaps a texture), declare `requiresReload(true)` and still
  guard your code: the guard turns the feature off immediately, the reload only refreshes assets.
- Your mixin JSON is your own (`mymod.mixins.json`). Core Lib does not load or enable your mixins for you.
- Never call `CoreLib.isEnabled` from a static initializer that may run before `CoreLibClient`; doing so simply
  returns `false`, which is safe.

---

## 5. Keybinds and the social API

### 5.1 Keybinds

The easiest way is the config builder: `.keybind("cycle_mode", GLFW.GLFW_KEY_G)` creates the bind, shows it in the
module settings and lists it on the **Keybinds** page grouped under the module. Modules do not get automatic toggle
binds; Core Lib itself only registers the **Open Core Lib Menu** bind (`corelib:open_menu`).

Binds without a config setting use the manager directly:

```java
Keybind open = CoreLib.keybinds().register(
    "my_feature",                   // module id
    "quick_toggle",                 // bind id, unique inside the module
    "Quick Toggle Feature",         // display name
    Bind.key(GLFW.GLFW_KEY_G, Bind.MOD_CTRL | Bind.MOD_SHIFT),   // default: Ctrl+Shift+G
    Keybind.Activation.PRESS,       // PRESS, RELEASE, HOLD, TOGGLE, DOUBLE_TAP
    Keybind.Context.IN_GAME         // ALWAYS, IN_GAME, IN_SCREEN, MODULE_ENABLED
);
open.setDescription("Toggles the feature without opening the menu.");

open.addListener(new Keybind.Listener() {
    @Override
    public void onPress() { /* pressed once */ }

    @Override
    public void onRelease() { /* released, for all activation modes */ }

    @Override
    public void onHold(int ticks) { /* every tick while held, HOLD mode */ }
});
```

- `Bind.key(glfwKey[, modifiers])`, `Bind.mouse(glfwButton[, modifiers])`, `Bind.UNBOUND`. Modifiers are
  `Bind.MOD_SHIFT`, `MOD_CTRL`, `MOD_ALT`, `MOD_SUPER`.
- Activation modes: `PRESS` fires once on press; `RELEASE` once on release; `HOLD` calls `onHold(ticks)` every tick
  while held; `TOGGLE` flips `isActive()` on each press; `DOUBLE_TAP` fires on two presses within 300 ms.
- Context rules: `ALWAYS` (game and screens), `IN_GAME`, `IN_SCREEN`, `MODULE_ENABLED` (only while the owning
  module is enabled; always false for `corelib` itself).
- Clicking a bind on the **Keybinds** page starts capture: press a key or mouse button (with optional modifiers),
  Delete or Backspace unbinds, Esc cancels. Two binds with the same combo show a red conflict chip naming the other
  bind.
- Mirror in vanilla Controls (on by default): Core Lib registers each bind as a vanilla `KeyMapping` in the
  **Core Lib** category via Fabric's `KeyBindingHelper` and keeps both sides in sync in both directions. Register
  binds in the `corelib` entrypoint (before Minecraft starts): a bind registered later still works in Core Lib but
  gets no Controls row, because vanilla only accepts new key mappings during startup. A key
  chosen in the Core Lib GUI (Settings **GUI Keybind**, Keybinds page or a module page) updates the Controls row at
  once and saves `options.txt`; a rebind, Reset or clear in Minecraft Controls updates the Core Lib bind, the GUI
  and `keybinds.json`. `setMirrorInVanilla(false)` stops syncing and sets the mirror rows to Not Bound;
  `setMirrorInVanilla(true)` pushes every registered bind into its mirror again. Minecraft Controls stores one key,
  so a bind with modifiers (Ctrl+G) is mirrored as its main key, and a change made in Controls removes the
  modifiers; Reset in Controls restores the Core Lib default bind. A key that clashes with a vanilla keybind is
  flagged in both screens.
- `CoreLib.keybinds().all()`, `.forModule(id)`, `.find(moduleId, id)`, `.conflictsOf(bind)`, `.hasConflict(bind)`,
  `.exportText()` / `.importText(text)`, `.save()`, `.reload()`, `.setMirrorInVanilla(bool)`.

Core Lib's own bind (`corelib` module): **Open Core Lib Menu** (default Right Shift, in game). It is the only
built-in keybind; add-on modules can add their own with the API above.

### 5.2 Teams and the social manager for nametag, outline and other add-on modules

`Social` stores UUID, last known name, list (`friend`, `enemy`, `neutral` or a team), note, tags and the date
added. Everything is local, in `config/corelib/social.json`. The only network request is the optional Mojang
name-to-UUID lookup; the player can turn it off (Social page, or `CoreLib.social().setNetworkLookupEnabled(false)`).

**Teams** are the player's custom lists: a name, a colour and the people assigned to it. They are shared by every
mod that uses them. If your mod reads teams (or shows team colours), register it once at startup so the **Social**
page lists it under **Used by**:

```java
public MyModule() {
    super(ModuleDescriptor.of("my_feature", "My Feature")/* ... */.build());

    // Shows this mod in the Social page "Used by" row (label: the module display name,
    // or the id as written when no module has that id).
    CoreLib.social().registerTeamUser("my_feature");
}
```

Call `registerTeamUser` from the module constructor or your `corelib` entrypoint (after `CoreLib.install`, which the
loader does for you). Blank ids are ignored, spaces around an id are trimmed and each id is kept once. An id that
is not a registered module is shown as written. The set is held in memory, so register again on every client start.
`CoreLib.social().teamUsers()` returns the registered ids. With no mod registered, the Social page shows "No mods
are using teams yet".

Teams are created, renamed and deleted through the same list calls as custom lists (`createList`, `renameList`,
`deleteList`), and members are assigned with `set(uuid, name, teamId, note, tags)`. Deleting a team moves its members
to Neutral.

```java
public final class OutlineModule extends AbstractModule {
    private final Config.BooleanValue useSocial;
    private final Config.ColorValue fallback;

    public OutlineModule() {
        super(ModuleDescriptor.of("my_outline", "My Outline")/* ... */.build());
        this.useSocial = config().bool("use_social_colors");
        this.fallback = config().color("fallback_color");

        // React when the player edits a list. The listener runs on the client thread.
        CoreLib.events().socialChanged().register((entry, removed) -> refreshOutlineCache());
    }

    /** Returns the outline color for a player, or 0 when they should get no outline. */
    public int outlineColor(UUID uuid) {
        if (!useSocial.get()) {
            return fallback.get();
        }

        Social social = CoreLib.social();

        if (social.isFriend(uuid)) {
            return social.getColor(uuid);      // the Friend list color
        }

        if (social.isEnemy(uuid)) {
            return social.getColor(uuid);      // the Enemy list color
        }

        // Neutral or a custom list: use the list color, or nothing for unknown players.
        return social.entry(uuid).isPresent() ? social.getColor(uuid) : 0;
    }
}
```

For nametags, the same pattern chooses text color or a badge:

```java
int color = CoreLib.social().isFriend(uuid) ? CoreLib.social().getColor(uuid)
          : CoreLib.social().isEnemy(uuid)  ? CoreLib.social().getColor(uuid)
          : 0xFFFFFFFF;
```

API summary:

- `Social.getRelation(UUID)` returns `Relation.FRIEND`, `ENEMY`, `NEUTRAL` or `CUSTOM` (for a user created list).
- `Social.isFriend(UUID)`, `isEnemy(UUID)`, `getColor(UUID)` (the list color, or neutral grey for unknown players).
  UUID lookups match the stored UUID first, then the online player's name, so players added by their Minecraft
  name (IGN) still match offline-mode or development UUIDs. Trade-off: on offline-mode or development UUIDs, a
  different account that uses a friend's IGN is treated as that friend.
- Name lookups (case-insensitive): `isFriend(String name)`, `isEnemy(String name)`, `getRelation(String name)`,
  `getColor(String name)` and `entry(String name)` accept the player's last known IGN.
- `Social.entry(UUID)` / `entry(String name)` return `Optional<Social.Entry>` with `uuid()`, `name()`, `listId()`,
  `note()`, `tags()`, `addedAt()`.
- `Social.entries()`, `lists()`, `list(id)`, `createList(name, color)`, `deleteList(id)`, `setListColor(id, argb)`,
  `renameList(id, name)`. Changing a list's color or name fires `socialChanged()` for every entry on that list.
- `Social.registerTeamUser(moduleId)` and `Social.teamUsers()`: list your mod in the Social page **Used by** row.
- `Social.set(uuid, name, listId, note, tags)`, `setNote(uuid, note)`, `remove(uuid)`.
- `Social.resolve(name)` returns a `CompletableFuture<Optional<UUID>>`; `addByName(name, listId, callback)` runs the
  callback on the client thread. Adding stores the account's canonical Minecraft in-game name (IGN) and UUID, not
  the typed letters; re-adding an existing account moves it to the new list and keeps its note and tags. Lookups
  are asynchronous, cached (successful lookups for 24 hours) and time out after 6 seconds (5 second connect
  timeout); when the network is off, offline, or the lookup fails, Core Lib matches the name against online
  players and the tab list.
- `Social.exportText()` / `importText(text)` use the same JSON as `social.json` (default lists, teams and entries).
  The Social page copies it to the clipboard and imports it back from the clipboard.
- Privacy: nothing is uploaded. Only `GET https://api.mojang.com/users/profiles/minecraft/<name>` is called, and only
  when lookups are enabled.

In the UI, players create teams with the round **+** button on the **Social** page (name and Create; Enter also
creates), right-click a team or default-list swatch to drop its colour editor down inside the panel, and delete a
team with its trash button. They add people by name in the **Add Player** panel (pick Friend, Enemy, Neutral or a
team; Enter or Add), click players from the **Online players** chips, or use the commands:
`/corelib social add <name> [list]`, `remove <name>`, `note <name> <note>`, `list`. The header search filters
teams and people.

---

## 6. Converting an existing mod: checklist

Use this for any existing Fabric 1.21.11 mod that you want to turn into a Core Lib add-on.

1. **Pick a unique module id** and keep it forever. Start it with your mod id (for example `myaddon_feature`); ids
   match `[a-z0-9_]+` and are shared by every add-on. Do not use `corelib`. The id is used in config files,
   profiles, keybinds and `CoreLib.isEnabled(...)`.
2. **Add Core Lib** as a dependency (section 1) and `"core-lib": ">=1.2.0 <2.0.0"` in `fabric.mod.json`.
3. **Create the module class** extending `AbstractModule` with a `ModuleDescriptor` (id, name, one-line description,
   version, author, icon, `enabledByDefault`, `requiresReload` if it swaps assets, `requires(...)` if it depends on
   another module; `.category(...)` is optional metadata and is not shown in Core Lib screens).
4. **Move your settings** into `configure(ConfigBuilder)`. Use `.description(...)` on each one, `.showIf(...)` for
   settings that only matter in some modes, and `.validator(...)` for limits. Delete your own config class once the
   values live in Core Lib's config.
5. **Take cached handles** for values used in render or tick code (`config.number("strength")` and friends) and
   replace field reads with `handle.get()`. Keep hot paths allocation-free.
6. **Move enable/disable logic** into `onEnable()` / `onDisable()`, per-tick work into `onTick()`, world hooks into
   `onWorldJoin(level)` / `onWorldLeave()`, and anything you drew on the HUD into `onHudRender(...)` or a
   `CoreLib.hud()` widget.
7. **Register the `corelib` entrypoint** and register the module. Remove the old manual feature toggle from your
   keybind/command code; the menu toggle, profiles and `/corelib toggle <id>` now control it.
8. **Guard every mixin** (and any event listener that runs your feature) with
   `if (ModuleGuard.off("your_id")) return;` or `if (!CoreLib.isEnabled("your_id")) return;` early. This is the step
   that makes the menu switch real. Test by disabling the module in the card and confirming that nothing of your
   feature runs.
9. **Convert keybinds** to `.keybind(...)` in the builder or `CoreLib.keybinds().register(...)`, with an activation
   mode and context. Remove the old `KeyMapping` or raw GLFW polling and the old keybind config file.
10. **Convert nametag/outline/team-like behavior** to read `CoreLib.social()` (`isFriend`, `isEnemy`, `getColor`,
    `entry`) instead of your own player list. Subscribe to `CoreLib.events().socialChanged()` to clear caches. If
    your mod uses teams, call `CoreLib.social().registerTeamUser("your_id")` at startup so it appears in **Used by**.
11. **Use `CoreLib.notify(...)`** for user-visible messages and `CoreLib.logger("your_id")` for log lines (prefix
    `[CoreLib/your_id]`), so errors and messages look consistent with the rest of the hub.
12. **Clean up**: remove old config files, duplicate menus and old keybind registration. Test toggling, reloading
    resources if `requiresReload` is set, saving a profile, exporting/importing it, restarting the game, and
    disabling/re-enabling the module in a world. Check the module card and the Core Lib log for errors, and use
    `/corelib toggle <id>` to test the switch from chat.

---

## 7. Standalone add-on project

Core Lib ships no modules. Keep each feature in its own Fabric mod for Minecraft 1.21.11 and add Core Lib as a
dependency. A minimal add-on project has these files:

```
your-mod/
  settings.gradle
  gradle.properties
  build.gradle
  src/main/resources/fabric.mod.json
  src/main/java/com/example/mymod/MyModEntrypoint.java
  src/main/java/com/example/mymod/MyModule.java
```

Every file in this layout is shown below.

### `settings.gradle`

```groovy
pluginManagement {
    repositories {
        maven { name = 'Fabric'; url = 'https://maven.fabricmc.net/' }
        mavenCentral()
        gradlePluginPortal()
    }
}
rootProject.name = 'mymod'
```

### `gradle.properties`

```properties
org.gradle.jvmargs=-Xmx2G
minecraft_version=1.21.11
loader_version=0.20.1
loom_version=1.19-SNAPSHOT
fabric_api_version=0.141.7+1.21.11
imgui_version=1.90.0
version=1.0.0
group=com.example
```

### `build.gradle`

```groovy
plugins {
    id 'net.fabricmc.fabric-loom-remap' version "${loom_version}"
    id 'java'
}

repositories {
    mavenLocal()      // for ./gradlew publishToMavenLocal in the Core Lib project
    mavenCentral()
}

dependencies {
    minecraft "com.mojang:minecraft:${minecraft_version}"
    mappings loom.officialMojangMappings()
    modImplementation "net.fabricmc:fabric-loader:${loader_version}"
    modImplementation "net.fabricmc.fabric-api:fabric-api:${fabric_api_version}"

    // Option 1: copy build/libs/core-lib-1.2.0.jar into libs/.
    modImplementation files("libs/core-lib-1.2.0.jar")
    // Option 2: publish Core Lib locally first, then replace the line above with:
    // modImplementation "dev.core:core-lib:1.2.0"

    // Dev runs do not load the ImGui jars nested inside Core Lib.
    runtimeOnly "io.github.spair:imgui-java-binding:${imgui_version}"
    runtimeOnly("io.github.spair:imgui-java-lwjgl3:${imgui_version}") {
        exclude group: "org.lwjgl"
        exclude group: "org.lwjgl.lwjgl"
    }
    runtimeOnly "io.github.spair:imgui-java-natives-windows:${imgui_version}"
    runtimeOnly "io.github.spair:imgui-java-natives-linux:${imgui_version}"
    runtimeOnly "io.github.spair:imgui-java-natives-macos:${imgui_version}"
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

tasks.withType(JavaCompile).configureEach {
    options.encoding = 'UTF-8'
    options.release = 21
}

def modVersion = project.version.toString()
processResources {
    inputs.property 'version', modVersion
    filesMatching('fabric.mod.json') {
        expand version: modVersion
    }
}
```

Do not add imgui-java or the Poppins fonts as mod dependencies, and do not bundle them: they are inside the Core Lib
jar. The `runtimeOnly` lines above only supply them to Loom dev runs (`runClient`); the game and the mod jar use the
nested copies in Core Lib.

### `fabric.mod.json`

```json
{
  "schemaVersion": 1,
  "id": "mymod",
  "version": "${version}",
  "name": "My Mod",
  "environment": "client",
  "entrypoints": {
    "corelib": [ "com.example.mymod.MyModEntrypoint" ]
  },
  "depends": {
    "fabricloader": ">=0.20.1",
    "minecraft": "~1.21.11",
    "java": ">=21",
    "fabric-api": "*",
    "core-lib": ">=1.2.0 <2.0.0"
  }
}
```

### `MyModEntrypoint.java`

```java
package com.example.mymod;

import dev.core.api.module.CoreLibEntrypoint;
import dev.core.api.module.ModuleRegistry;

public final class MyModEntrypoint implements CoreLibEntrypoint {
    @Override
    public void register(ModuleRegistry registry) {
        registry.register(new MyModule());
    }
}
```

### `MyModule.java`

```java
package com.example.mymod;

import dev.core.api.config.ConfigBuilder;
import dev.core.api.module.AbstractModule;
import dev.core.api.module.ModuleCategory;
import dev.core.api.module.ModuleDescriptor;

public final class MyModule extends AbstractModule {
    public MyModule() {
        super(ModuleDescriptor.of("mymod_feature", "My Feature")
            .description("Short line shown on the All Mods card")
            .version("1.0.0")
            .author("You")
            .category(ModuleCategory.UTILITY)
            .iconItem("minecraft:compass")
            .enabledByDefault(true)
            .build());
    }

    @Override
    protected void configure(ConfigBuilder builder) {
        builder.category("General")
            .toggle("enabled", true)
                .description("Show the feature.")
            .slider("strength", 1.0, 0.0, 2.0, 0.05, "x");
    }
}
```

Build the add-on with `./gradlew build`. Put `core-lib-1.2.0.jar` and your mod jar in the player's `mods/` folder
(or bundle Core Lib with `include`, see section 1). On client start, Core Lib calls the `corelib` entrypoint and
registers your module. It appears in **All Mods** with its setting count, its sidebar row and its generated
settings page.

### Module id rules

- Module ids must match `[a-z0-9_]+` and are unique across all add-ons. Duplicate ids are rejected and logged.
- Start ids with your mod id (for example `mymod_feature`) to avoid collisions.
- Do not use `corelib` as a module id: Core Lib uses it for its own settings, keybinds and theme.
- Keep an id stable after release: config files, profiles, keybinds and `CoreLib.isEnabled(...)` all use it.

---

## 8. Other services you will use

### HUD helper

```java
Hud.Widget widget = CoreLib.hud().registerText(
    "my_feature", "feature_status", "Feature status",
    () -> rainbow.get() ? "Feature: on" : "Feature: " + mode.get(),
    0xFF66D9FF
);
// or a custom renderer with a fixed size:
Hud.Widget box = CoreLib.hud().register("mymod", "panel", "My panel", 60, 14, (graphics, font, w, x, y, scale) -> {
    graphics.drawString(font, "hi", x, y, 0xFFFFFFFF);
});
```

The text supplier runs every frame: keep it cheap and allocation-free. Widgets are positioned in
`config/corelib/hud.json` (anchor, x/y offset, scale, visible). Players manage them on the **HUD** page: it has an
**Open HUD Editor** button (`CoreLib.openHudEditor()`) for the drag editor and lists every widget with its own
Anchor, Scale, Visible, Module, offset and Reset controls. In the editor, click a widget to select it, drag it, or
use the right panel for Anchor, Scale, Visible, Module enabled, Reset Position and Done (Done or Esc goes back to
the HUD page). Widgets of disabled modules are hidden automatically; `corelib` widgets are always drawn.

Since `Hud.registerText` computes width from the current text, a widget whose text is empty uses its label in the
editor so it can still be selected.

### Notifications

`CoreLib.notify(NotificationType.INFO | SUCCESS | WARNING | ERROR, "Title", "Message")`. Toasts are dark frosted
pills drawn by the ImGui overlay (also while no Core Lib screen is open). They stack in the corner chosen in
**Settings -> Notifications** (four corners) and stay for the configured duration (1000-15000 ms, default from
`Notifier.defaultDuration()`). `CoreLib.notifier().show(type, title, message, durationMs)` uses a custom duration;
`clear()` removes all. The **Enable Notifications** toggle in Settings calls `CoreLib.notifier().setEnabled(boolean)`;
`CoreLib.notifier().enabled()` reports the state (default `true`, saved in `notifications.json`). While disabled,
toasts are not shown and active ones are cleared. Core Lib already notifies on module toggles, profile loads,
imports/exports, errors and reloads.

### Changelog

The **Changelog** page reads the Modrinth project pages linked in `config/corelib/changelog.json`. Core Lib creates
the file with `"schema": 1` and `"links": []` when it is missing. Each entry in `links` can be a Modrinth project
page URL (for example `https://modrinth.com/mod/sodium`), a link without `https://`, or a bare project slug.
When links are set, Core Lib loads up to 12 recent versions per project from the public Modrinth API in the
background (version name, release type, date, Minecraft versions, loaders and changelog text). It refreshes when
the file changes and when the page opens after 5 minutes. With no links, the page shows an empty state and makes
no network requests. There is no bundled changelog, no download link and no update toast, pill or banner.

### Profiles

- **Global profiles** capture the enabled state of every module plus every setting of every module (including
  colour animation `meta`), for example "PvP", "Clean" or "Screenshots". Stored as
  `config/corelib/profiles/<name>.json`.
- **Module profiles** capture only one module's settings and colour animation `meta`, in
  `config/corelib/profiles/module/<module_id>/<name>.json`.
- API: `CoreLib.profiles().saveGlobal(name)`, `applyGlobal(name)`, `deleteGlobal(name)`, `renameGlobal(old, new)`,
  `global()`, `cycle()`, `current()`, `exportGlobal(name)`, `importText(text)`, plus `module(id)`,
  `saveModule(id, name)`, `applyModule(id, name)`, `deleteModule(id, name)`.
- Keybinds travel with profiles. A global profile stores every module's enabled state and values, plus a `keybinds`
  object with every registered bind (bind combo, activation mode, context) including the `corelib` open-menu bind
  and any binds added by modules with `CoreLib.keybinds().register(...)`. Keybinds declared as config
  settings are already part of the module values. A module profile stores that module's values and its keybinds.
  Applying a profile restores the binds; binds that are not registered at apply time are ignored.
- Text export starts with `CORE1:` followed by URL-safe Base64 JSON and includes the keybinds. The **Profiles** page
  saves global profiles, applies, exports (clipboard plus `config/corelib/exports/profile-<name>.txt`) and deletes
  them, imports from a valid clipboard export first and otherwise from the newest exported file, and manages
  per-module profiles with a module picker. `importText` accepts `CORE1:` text (line breaks are ignored) and raw
  profile JSON with a `modules` object; the profile is checked and saved before the call returns.
- Profile files are small, so `saveGlobal`, `saveModule`, `importText` and `renameGlobal` write them before
  returning. Export, apply and import therefore see a saved profile right away. Applying a profile merges its
  values and `meta` into each config through `importJson(..., true)`, so settings missing from an older profile keep
  their current value. Profiles save complete colour `meta` (Static when a colour is not animated), so applying a
  profile restores the exact saved look; they also store each module's config `schema` so older profiles run config
  migrations when applied. The **Keybinds** page has its own clipboard Export/Import for bind text alone
  (`CoreLib.keybinds().exportText()` / `importText(text)`).

### Events

`CoreLib.events()` has three copy-on-write events (firing allocates nothing):

- `moduleToggled()` -> `ModuleToggledEvent#onToggled(Module module, boolean enabled)`
- `socialChanged()` -> `SocialChangedEvent#onChanged(Social.Entry entry, boolean removed)`
- `profileApplied()` -> `ProfileAppliedEvent#onApplied(Profiles.Profile profile, boolean global)`

Register once and keep the listener; `unregister(listener)` is available.

### Commands

All commands are client-side (`/corelib ...`):

- `/corelib` - open the menu
- `/corelib toggle <module>` - toggle a module
- `/corelib reload` - reload resources and clear reload badges
- `/corelib profile list | save <name> | load <name>`
- `/corelib social list | add <name> [list] | remove <name> | note <name> <note>`

### Threading model

- Config, keybind, social, profile, HUD, theme and notification saves run on Core Lib's IO executor; writes are
  debounced and atomic (write to a temp file, then move).
- Profile files are written synchronously (small files) so Save, Export and Apply stay consistent; the export
  copy in `config/corelib/exports` is written at the same time. The Social manager snapshots its JSON on the
  client thread and writes on the IO executor, so saves never race with edits.
- Mojang lookups run on the IO executor; file polling runs once per second on the client thread. Listing saved
  profiles, reading a profile when applying it, and clipboard profile export/import read small files on the client
  thread.
- UI state, config mutations, events and module callbacks run on the client thread. Social callbacks are dispatched
  back to the client thread for you.
- Read config handles on the client thread (render, tick and callbacks). Handles read the same value array that
  the UI writes on the client thread, so a read is an array access with no lock and no allocation.

### Data formats at a glance

| File | Contents |
| --- | --- |
| `config/corelib/modules.json` | `schema`, `auto_disable_on_crash`, `enabled` map, `last_used` map |
| `config/corelib/<module_id>.json` | `schema`, `module`, `values` map, optional `meta` (color animation) |
| `config/corelib/keybinds.json` | `schema`, `mirror`, `binds` map keyed by `module:id` (`bind`, `activation`, `context`, `name`) |
| `config/corelib/social.json` | `schema`, `network`, `lists` array (`id`, `name`, `color`), `entries` array (`uuid`, `name`, `list`, `note`, `added_at`, optional `tags`), lookup cache |
| `config/corelib/profiles/<name>.json` | `schema`, `name`, `created_at`, `modules` map (`enabled`, `values`), `keybinds` map keyed by `module:id` (`bind`, `activation`, `context`) |
| `config/corelib/profiles/module/<module_id>/<name>.json` | `schema`, `name`, `created_at`, `values`, `keybinds` for that module |
| `config/corelib/hud.json` | `schema`, `widgets` map keyed by `module:id` (`x`, `y`, `scale`, `anchor`, `visible`) |
| `config/corelib/theme.json` | `schema` 3, `preset`, `glass` (`light`, `dark`, `gray`, `white`), `light`, `accent`, `accent_override`, `radius`, `ui_scale`, `animation_speed`, `font_scale` (schema 1 files migrate to Midnight Dark and keep the scale values; schema 2 light files still using Snow without an accent override also move to Midnight Dark and keep a custom radius). `ThemeManager.glass()` / `setGlassStyle(GlassStyle)` read and set the finish; `applyPreset(id)` switches the palette; `setAccent(int)` sets a custom accent and `clearAccentOverride()` returns to the preset accent |
| `config/corelib/notifications.json` | `schema`, `enabled`, position, default duration |
| `config/corelib/exports/` | clipboard alternatives written by the UI: `all-settings.json`, `profile-<name>.txt` |

### Common pitfalls

- Calling `config()` or `CoreLib.modules()` from a static field initializer can run before Core Lib is installed.
  Do it in the constructor or `onEnable()`.
- Keep setting ids stable: handles are looked up by id and profiles store values by id.
- `Validator` returns `null` when the value is valid, not `true`.
- Register keybinds from the `corelib` entrypoint: a bind registered after Minecraft has started works in Core
  Lib but gets no Controls row (Core Lib logs a warning and creates no mirror).
- Mirror rows exist in Minecraft Controls for the whole session: `setMirrorInVanilla(true)` pushes every registered
  bind into its mirror, and `setMirrorInVanilla(false)` stops syncing and sets the mirror rows to Not Bound. Vanilla
  has no API to unregister a `KeyMapping`, so the rows stay (shown as Not Bound) until the next restart. Minecraft
  Controls cannot store modifier combos: a bind with modifiers appears there as its main key, and editing it in
  Controls removes the modifiers. On startup Core Lib pushes its saved binds into the mirrors, so a key saved in
  Core Lib is not overwritten by an older `options.txt`.
- A keybind with `Context.IN_GAME` does nothing while a screen (including the Core Lib menu) is open. Use `ALWAYS`
  if the bind must also work inside your own screens.
- HUD text suppliers are called every frame; do not allocate strings there when avoidable (use cached fields or
  `StringBuilder` reuse).
- Mixins are not automatically disabled: forgetting the `CoreLib.isEnabled` guard is the most common conversion bug.
