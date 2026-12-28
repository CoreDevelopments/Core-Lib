# Core Lib

**The shared API and hub library for your Minecraft 1.21.11 mods.** Core Lib is a client-side Fabric library and
menu host. It ships **no built-in feature modules**. A separate add-on mod for Minecraft 1.21.11 depends on
Core Lib and registers its modules through the `corelib` entrypoint; each module then gets a card in Core Lib's
**All Mods** list with an instant enable/disable switch and its own auto-generated settings page, plus shared
config persistence, keybinds, teams (shared player lists), a social manager, profiles, themes,
changelog, toast notifications, HUD placement and a `/corelib` command. The interface is a frosted glass window
drawn with **Dear ImGui** and the Poppins font. It
starts in the Midnight theme: deep blue slate with dark glass.
It is inspired by the idea of hub libraries such as WalksyLib. All code and art in this repository are original.

- **Minecraft:** 1.21.11 (Fabric Loader 0.20.1, Fabric API 0.141.7+1.21.11, Java 21, Mojang mappings)
- **Environment:** client only. Core Lib has no server code, no gameplay mixins and no networking besides the
  optional Mojang name-to-UUID lookup.
- **Compatibility:** built to sit next to Sodium, Iris, Embeddium and Mod Menu. Mod Menu is integrated when present
  and is only a compile-time dependency, so Core Lib starts without it.
- **Public API:** `dev.core.api` (API version `1`, string `1.0.0`). Implementation: `dev.core.impl`.
- **No bundled modules:** Core Lib is an API library. Modules and settings come only from add-on mods that
  declare `core-lib` as a dependency and register through the `corelib` entrypoint.

![Core Lib icon](src/main/resources/assets/core-lib/icon.png)

## Repository layout

```
build.gradle, settings.gradle, gradle.properties   Fabric Loom 1.19 build (root = Core Lib)
src/main/java/dev/core/api/                        Public API: CoreLib facade, modules, configs, keybinds, social, themes, notifications, HUD, profiles, events
src/main/java/dev/core/impl/                       Hidden implementation (changelog, module, config, keybind, social, profile, notify, hud, theme, imgui, ui, util)
src/main/java/dev/core/mixin/                      Three client mixins for the ImGui overlay (title screen warm-up, frame hook and shutdown)
src/main/resources/                                fabric.mod.json, mixin JSON, access widener, lang file, original icon
src/AI_PROMPT.md                                   Prompt for an AI coding tool that adds Core Lib support to a mod
DEVELOPER_GUIDE.md                                 How to depend on Core Lib and build an add-on mod for Minecraft 1.21.11
```

## Build

Gradle runs with **JDK 25** because Fabric Loom 1.19 requires it to run; the mod itself is compiled with a Java 21
toolchain (`options.release = 21`). If a JDK 21 toolchain is not installed, Gradle provisions one.

Git Bash on Windows:

```bash
export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-25.0.5.8-hotspot"   # any JDK 25
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew build
```

Linux/macOS:

```bash
JAVA_HOME=/path/to/jdk-25 ./gradlew build
```

Outputs:

- `build/libs/core-lib-1.2.0.jar` - the Core Lib mod jar (plus `-sources.jar`); it has no built-in modules and
  bundles the Dear ImGui Java binding, the LWJGL3 backend and the Windows, Linux and macOS natives as Jar-in-Jar
- `./gradlew publishToMavenLocal` publishes `dev.core:core-lib:1.2.0` for other local projects

### UI stack

- **Dear ImGui** through **imgui-java 1.90.0** (binding, LWJGL3 backend, natives for Windows, Linux and macOS).
  Version 1.90.0 is pinned on purpose: it is the release that works with the LWJGL 3.3.3 that Minecraft 1.21.11
  ships. Newer imgui-java builds call LWJGL memory functions that do not exist in that version.
- **Poppins** fonts (Regular, Medium, SemiBold, Bold) in `assets/core-lib/fonts/`, baked into the font atlas in
  21 sizes so every UI text size stays crisp.
- Consumers do not add any of this: the libraries travel inside the Core Lib jar and mods only compile against
  `dev.core.api`.

### Running in development

```bash
./gradlew :runClient    # Core Lib alone: empty All Mods ("No modules registered")
```

Core Lib has no example feature. Run your own add-on mod's client (`./gradlew runClient` in that project) to see its
features in Core Lib.

Mod Menu is included in the dev run through `modLocalRuntime "com.terraformersmc:modmenu:17.0.1"`. It is not shipped
with Core Lib: the Mod Menu entrypoint compiles against `modCompileOnly`, so nothing breaks when Mod Menu is absent
at runtime.

## Features

### Module system (the host)

- Core Lib ships **no modules of its own**. Add-on mods for Minecraft 1.21.11 register modules through the
  `corelib` entrypoint (`CoreLibEntrypoint#register(ModuleRegistry)`) or `CoreLib.register(...)`. Registration is
  idempotent per id; duplicate ids are rejected and logged.
- Mod Menu: when Mod Menu is installed, Core Lib's own entry gets a config button that opens **All Mods**. Every
  mod that registers at least one module through the `corelib` entrypoint also gets its own **Config** button; it
  opens the shared panel on that mod's first module page (the **All Mods** pill and the previous / next module
  arrows reach its other modules). `CoreLib.modules().owner(moduleId)` returns the Fabric mod id of a module
  registered through the entrypoint.
- Each module declares a `ModuleDescriptor`: id, display name, one-line description, version, author, optional
  category metadata (`Combat`, `Visual`, `Utility`, `World`, `Social`, `Misc`; kept in the descriptor for mods
  and tools, not shown on cards), an icon (vanilla item or texture), default enabled state, `requiresReload` and
  module dependencies (`requires("other_module")`).
- Lifecycle callbacks: `onEnable`, `onDisable`, `onTick`, `onHudRender`, `onWorldJoin`, `onWorldLeave`,
  `onSettingsChanged`. All optional.
- `CoreLib.isEnabled("my_feature")` is a fast, allocation-free switch for other mods' mixins, plus the `ModuleGuard`
  helper (`on`, `off`, `runIfEnabled`).
- Enabled state persists in `config/corelib/modules.json`. Toggling applies immediately without a restart, fires
  `ModuleToggledEvent` and calls `onEnable`/`onDisable`.
- Modules with `requiresReload = true` show a **Reload needed** badge after a toggle; clicking the badge (or
  `/corelib reload`) reloads resources and clears it.
- Crash isolation: an exception in any callback is logged with the module id, recorded on the module, shown as an
  error toast and the module is auto-disabled (switch it back on with the card toggle). Its card shows a red
  **Error** badge with the message.
- Module dependencies: enabling a module whose required module is disabled is refused with a clear message.

### The menu

Opened with **Right Shift** (rebindable) or the Mod Menu config entry. The screen draws a blurred game background
and then a rounded frosted-glass window with **Dear ImGui** in the middle of the screen. The window has a fixed
design size of 1080 x 700 (a 1.5:1 shape), so the blurred game stays visible on every side; it shrinks to fit
windows smaller than that size. The menu plays a short opening animation: the dark wash fades in, the
window rises and settles into place, and the page content (cards included) fades and slides up in a staggered
order. Clicks are ignored until the motion ends. The Dear ImGui fonts, shaders and font texture are built when
the title screen opens, so the first menu open does not stall. A rounded glass sidebar fills the left side of
the window: a brand block with the accent mark, the name and the installed version, then a **MODULES** group
with **All Mods** (module count) and one row per module (enabled dot, name, setting count) and a **GENERAL**
group with **Appearance**, **Settings**, **Keybinds**, **HUD**, **Social**, **Profiles** and **Changelog**. The
selected row is highlighted. The sidebar footer holds a blue **Discord** button (temporary; it opens
`https://discord.com` until the server invite is set); the row list scrolls with the mouse wheel when the window is
too short for it.
Each page has a large title with a subtitle on the left. Module pages and Appearance add a **Reset** button, and
the All Mods, module, Social and Keybinds pages add a search field on the right (Changelog adds it when Modrinth links are set). Module pages add an **All Mods** back pill, round previous / next module
buttons and a "Module NN of NN" counter above the title, with a rounded icon tile beside the title, its author
and version and its description. Drop-downs, checklists, the list editor and the anchor picker open inside the
Core Lib window as rounded glass panels above the page; a colour editor drops down inside its own row or panel
and pushes the content below it down; buttons, toggles, sliders, rows,
switches and cards are drawn on the ImGui draw list. Everything is rounded: cards, tiles, panels and popups
follow the theme corner radius; buttons, fields, chips, keybind buttons and switches are pills; slider thumbs
and color picker knobs are round; sidebar and section labels are small uppercase text with a rule. The window
scales with the game window size and the **UI Scale** and **Font Scale** settings; it keeps its shape unless the
game window is too small to fit it.

- **Sidebar:** the brand block and the **All Mods** row open the All Mods grid; a module row opens that module
  page and shows an accent dot with a soft ring when the module is enabled, a dim dot when it is disabled, and
  the number of its settings; the **GENERAL** rows open the other pages. The selected row stays in view when the
  row list scrolls, and a thin scrollbar appears inside the sidebar when it does. The blue **Discord** button in
  the footer opens the Discord link in the browser.
- **All Mods (home):** **All** / **Enabled** / **Disabled**
  filter pills with a filtered module count on the right, then module cards in a two-column grid of rounded cards
  (one column in very small windows): rounded icon tile, name, author and version line and a pill switch in the
  top row, a two-line description, and an info pill at the bottom left (**N settings**, **No settings**, or the
  red **Error** / amber **Reload needed** state) with a chevron at the bottom right. Cards do not show
  categories. On hover the card brightens and its chevron turns accent. Click or right-click a card to open its
  settings page; click the switch to enable or disable the module without leaving the grid.
- **Module pages:** each section has a small uppercase label with a rule, and settings are full-width rounded
  tiles in one column. **General** starts with **Mod Enabled**, then reset arrows on changed rows, pill switches,
  rounded sliders with round thumbs and value boxes, pill
  drop-downs, multi-select checklists, rounded colour swatches (right-click drops the colour editor down inside
  the row; right-click again or press Esc to close it), pill keybind
  buttons, rounded text fields and a list editor. Notice cards appear for **Reload needed** (with a Reload now button) and for the last crash
  message.
- **All Mods / module search:** the page search field filters cards or settings by name, id, author or
  description.
- **Keybinds:** lists every keybind grouped by module with conflict chips, click-to-capture rebinding (key or mouse
  button, modifiers, Delete/Backspace to unbind, Esc to cancel), a **Mirror in vanilla Controls** toggle, and
  clipboard export/import. The Core Lib menu key and every add-on keybind also appear in Minecraft's **Options ->
  Controls -> Key Binds** under the **Core Lib** category.
- **Social:** the page opens with a **Teams** panel: a round **+** button that opens a short create row (team name
  and Create, Enter also creates), every team as a row with its colour swatch (right-click drops the colour editor
  down inside the panel), name, member names and a delete button, the helper line "Teams are shared by every mod
  that uses them." and a **Used by** row with a chip for each mod that called `Social.registerTeamUser`. Below: an
  Add Player panel (name field, list picker that includes teams, Add, Enter also adds), optional online-player
  chips, people rows, the **Default lists** (Friend / Enemy / Neutral) with colour swatches, and Options (Mojang
  name lookup toggle, copy / import). Adding a name stores the account's UUID and in-game name (IGN). The header
  search filters teams and people.
- **Profiles:** save the current setup as a global profile (every module state, every setting value and colour
  animation meta, plus keybinds), apply/export/delete profiles, and per-module profiles with a module picker.
  **Export** copies a `CORE1:` text to the clipboard and saves `config/corelib/exports/profile-<name>.txt`.
  **Import** uses a valid exported profile on the clipboard first, then the newest exported file.
- **Appearance:** accent colour swatch (right-click for the colour editor), **Color Theme** dropdown, **Glass Style**
  dropdown (Light, Dark, Gray, White), UI Scale, Font Scale, Corner Radius (roundness of the window corners) and
  Animation Speed sliders, and tools for the HUD page, Reload Resources, Export/Import and a two-step **Reset
  all**. There is no About section.
- **Settings:** the **GUI Keybind** row for the Core Lib menu keybind (the same bind as **Open Core Lib Menu** in
  Minecraft Controls and on the Keybinds page), and **Notifications**: an **Enable
  Notifications** toggle, notification corner, time on screen and a **Show Toast** test button (disabled while
  notifications are off).
- **Changelog:** updates pulled from the Modrinth project pages linked in `config/corelib/changelog.json`. With no
  links it shows an empty "No Modrinth pages linked yet" card. Linked pages show release cards with the project
  name, version name, Release / Beta / Alpha chip, date, Minecraft versions and loaders and the version changelog.
- **HUD:** see the HUD helper below. The page lists every widget with its settings and has an **Open HUD Editor**
  button for the drag editor.
- **Toasts:** dark frosted pills drawn by the ImGui overlay when no Core Lib screen is open - newest first, coloured
  ring icon, click to dismiss, in the corner picked in Settings. Notifications can be turned off in Settings.

### Themes and appearance

There are 11 built-in color themes: **Midnight**, **Slate**, **Snow**, **Neon**, **Ember**, **Ocean**, **Forest**,
**Rose**, **Amber**, **Ice** and **Graphite**, with an accent color picker (Static, Rainbow and Gradient modes, HSV
square, hue and alpha bars, hex input and a **Reset** button that restores the default). Right-click any colour swatch (accent, module colour
setting, team or default-list swatch) to drop the colour editor down inside the row or panel it belongs to
(right-click again or press Esc to close it); the content below moves down to make room. Left-click on a swatch
does nothing. Each theme has four glass finishes: **Light Glass**, **Dark Glass**, **Gray
Glass** and **White Glass**. **Midnight** with **Dark Glass** is the default: deep blue slate with a blue accent.
Corner radius (0 to 24), UI scale, font scale and animation speed are adjustable. Themes apply to every Core Lib
screen, popup, colour editor and toast, and persist in `config/corelib/theme.json` (schema 3 with `preset` and
`glass`; old schema 1 files migrate to Midnight Dark and keep the scale values; old schema 2 light files that still
use the Snow preset without an accent override also move to Midnight Dark and keep a custom corner radius).

### Changelog

The **Changelog** page is driven by the Modrinth project pages linked in `config/corelib/changelog.json`. Core Lib
creates the file on first start with `"schema": 1` and an empty `"links"` array. Add Modrinth project page links
(for example `https://modrinth.com/mod/sodium`), links without `https://`, or bare project slugs. Each link loads up
to 12 recent versions from the public Modrinth API in the background, including the version name, release type,
date, Minecraft versions, loaders and the changelog text. Updates refresh when the file changes and when the page
is opened after 5 minutes. Core Lib does not add download buttons, update notices, update banners or update pills.

### Config API

See [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md#3-declare-settings-and-read-them-quickly) for the full guide. In short:

- Fluent `ConfigBuilder` with toggle, integer slider, float slider (step and unit), color, enum dropdown, text field,
  keybind, multi-select checklist, string list, button, label, separator, categories and groups.
- Per-setting description tooltip, validator, `onChange`, `showIf` conditional visibility, reset to default, and
  restart/reload hints.
- JSON per module in `config/corelib/<module_id>.json`; debounced background saves (atomic temp-file writes), load
  on start, schema versioning with migration hooks, live reload when a file changes on disk.
- Typed access: `config.getBoolean("x")` plus cached handles (`config.number("strength").get()`) that read an array
  slot with no map lookup and no allocation.
- Auto-generated module pages with search, grouped category/group panels, sliders, dropdowns, checklists, the
  colour editor, key capture, per-row reset arrows and a page **Reset** button. **Reset all**, **Export all settings**
  and import live on the Appearance page; global and per-module profiles are managed on the Profiles page.
- Profiles: global profiles capturing every module's enabled state and settings (plus keybinds), and per-module
  profiles. Import/export through the clipboard (`CORE1:` text) and files.

### Keybind manager

- Central registry via `.keybind(...)` in the config builder or `CoreLib.keybinds().register(...)`; every bind shows
  on the **Keybinds** page grouped by module, with a conflict chip when two binds share the same combo.
- Keyboard and mouse buttons, modifier combos (Shift, Ctrl, Alt, Super), activation modes (Press, Release, Hold,
  Toggle, Double-tap), context rules (Always, In game, In screen, Module enabled), unbound state and click-to-capture
  rebinding (Delete/Backspace clears, Esc cancels).
- Core Lib's only built-in keybind is **Open Core Lib Menu** (default Right Shift). Add-on modules can declare their own keybinds through the config builder or keybind manager.
- Mirror in vanilla Controls (on by default): every bind registered in the `corelib` entrypoint is registered as a
  vanilla `KeyMapping` in the **Core Lib** category of Minecraft's Controls screen. Changing a key in the Core Lib
  GUI (the Settings **GUI Keybind** row, the **Keybinds** page or a module page) updates the Controls row at once and
  saves `options.txt`. Rebinding, Reset or clearing the row in Minecraft Controls updates the Core Lib bind, the GUI
  and `keybinds.json`. Turning mirroring off sets the mirror rows to Not Bound and stops syncing; turning it on
  pushes every bind again. Minecraft Controls stores one key (no modifier combos), so a Core Lib bind like Ctrl+G
  appears there as its main key and editing it in Controls removes the modifiers. Reset in Controls restores Core
  Lib's default key. A key that is also used by another Minecraft keybind is flagged in Core Lib (the **Conflict**
  chip in the keybind lists, a warning icon on module pages) and marked yellow in Controls. A bind registered after
  Minecraft has started still works in Core Lib but gets no Controls row.
- Listener callbacks: `onPress`, `onRelease`, `onHold(ticks)`.
- Clipboard export/import, and binds are included in profiles.

### Teams and the social manager

- **Teams** are user-defined groups of players shared by every mod that uses them. A team is a custom list (id, name,
  colour) in `config/corelib/social.json`; its members are the people assigned to that list. A fresh install has no
  teams, so the Teams panel shows "No entries".
- **Shared use:** a mod that reads teams calls `CoreLib.social().registerTeamUser("your_mod_id")` once at startup.
  The Social page then lists that mod under **Used by**. With no such mod the row shows "No mods are using teams
  yet". `Social.teamUsers()` returns the registered mod ids. Spaces around an id are trimmed; an id that is not
  a registered module is shown as written.
- **Social page:** the top panel has a round **+** button (turns into an **x** while open) that opens a create row
  with the cursor already in the team name field; **Create** or Enter makes the team (a blank or duplicate name is
  refused with a toast, and creating a team clears the header search). Each team row shows a colour swatch
  (right-click it for the colour editor), the name, the member count and names (or "No members yet"), and a delete
  button that moves
  its members to Neutral. Under the rows are the helper line "Teams are shared by every mod that uses them.", a
  divider and the **Used by** chips.
- Below the panel: **Add Player** (name field, list picker with Friend / Enemy / Neutral and every team, Add button;
  creating a team selects it in the picker), optional **Online players** chips read from the tab list, the people
  rows (every stored person, with a remove button; the header search filters them by name, list or note), **Default
  lists** (Friend / Enemy / Neutral) with counts and colour swatches, and **Options** (Mojang name lookup toggle,
  clipboard copy / import). The header search filters teams and people by name.
- Add by: typing a name (asynchronous Mojang lookup with 6 s timeout, 24 h cache and an offline fallback that matches
  online players and the tab list), clicking players in the **Online players** chips, or `/corelib social add <name> [list]`.
- Each entry stores UUID, last known name, list (Friend, Enemy, Neutral or a team), optional note, optional tags and
  the date added.
- API: `Social.getRelation(UUID)`, `isFriend(UUID)`, `isEnemy(UUID)`, `getColor(UUID)`, `entry(...)`,
  `lists()`, `createList(name, color)`, `deleteList(id)`, `setListColor(id, argb)`, `renameList(id, name)`,
  `registerTeamUser(moduleId)`, `teamUsers()`, plus `SocialChangedEvent`. The developer guide shows how nametag,
  outline and other add-on modules use it.
- Privacy: stored locally in `config/corelib/social.json`, never uploaded. The only request is the Mojang name
  lookup, which can be turned off.

### Extra shared services

- **Notifications:** `CoreLib.notify(Type, title, message)` with dark frosted toast pills (info, success, warning,
  error), configurable corner (four positions), duration (1-15 s) and an **Enable Notifications** toggle in
  Settings (`CoreLib.notifier().enabled()` / `setEnabled(boolean)`). Used for module toggles, profile changes,
  imports/exports, errors and reloads.
- **HUD helper:** register text lines or custom renderers with `CoreLib.hud()`. The **HUD** page (sidebar -> HUD,
  or `CoreLib.openHudEditor()`) has an **Open HUD Editor** button for the drag editor and lists every widget with
  all of its settings: anchor (9 positions), scale (0.5x-3x), Visible, the Module switch, position offset and
  Reset. The HUD editor shows the world with every widget outlined and tagged; click a widget to select it, drag
  it to move it, and use the right panel for the same settings, or finish with **Done** / Esc to go back to the
  HUD page. Positions persist in `config/corelib/hud.json`.
- **Logger helper:** `CoreLib.logger("my_feature")` writes `[CoreLib/my_feature]` prefixed lines.
- **Client command `/corelib`:** opens the menu; `/corelib toggle <module>`, `/corelib reload`,
  `/corelib profile list|save|load <name>`, `/corelib social list|add|remove|note`.

### How to make an add-on mod

Core Lib has no example feature of its own. Every feature you see in it comes from a separate mod that registers a
module. To make one:

1. Build Core Lib once: `./gradlew build` writes `build/libs/core-lib-1.2.0.jar`. `./gradlew publishToMavenLocal`
   also puts `dev.core:core-lib:1.2.0` in your local Maven folder (`~/.m2/repository`) for other projects on this PC.
2. Make a Fabric client mod for Minecraft 1.21.11 (Loom, Java 21, Mojang mappings).
3. Add Core Lib to the new mod's `build.gradle`: copy `core-lib-1.2.0.jar` into its `libs/` folder and add
   `modImplementation files("libs/core-lib-1.2.0.jar")`, or add `mavenLocal()` and use
   `modImplementation "dev.core:core-lib:1.2.0"`. Do not add Dear ImGui or Poppins as mod dependencies; they are
   inside the Core Lib jar. For `./gradlew runClient` in the new mod, also add the `runtimeOnly` ImGui lines from
   [Dev runs need the ImGui runtime jars](DEVELOPER_GUIDE.md#dev-runs-need-the-imgui-runtime-jars).
4. In `fabric.mod.json` set `"environment": "client"`, put `"core-lib": ">=1.2.0 <2.0.0"` in `depends`, and add the
   `corelib` entrypoint.
5. In the entrypoint register an `AbstractModule` with a `ModuleDescriptor` and `configure(ConfigBuilder)`. Keep
   module ids unique (`[a-z0-9_]+`; start them with your mod id, for example `myaddon_feature`).
6. Start the mod (`./gradlew runClient`). Core Lib lists each module as a feature card in **All Mods** and as a
   sidebar row, with its own auto-generated settings page. Values save to `config/corelib/<module_id>.json`. If Mod
   Menu is installed, the mod also gets its own **Config** button that opens its first feature page.

Only mods that register a module through the `corelib` entrypoint get a Mod Menu button. A mod that only depends on
Core Lib adds nothing, and Core Lib does not read other mods' config files. Use the AI prompt below to let an AI
coding tool do the integration, or see [Start here](DEVELOPER_GUIDE.md#start-here-the-simple-version) in the developer
guide for the same steps with code.

### Do I need to publish Core Lib to GitHub or Modrinth?

No, not for building or playing with your own mods on this PC.

- **Build time:** the other mod compiles against `libs/core-lib-1.2.0.jar` (copy it from Core Lib's `build/libs/`) or
  against `dev.core:core-lib:1.2.0` after `./gradlew publishToMavenLocal`.
- **Dev runs:** a `modImplementation` dependency already puts Core Lib on the dev runtime classpath, so
  `./gradlew runClient` in the other mod starts both mods together.
- **Normal game:** put `core-lib-1.2.0.jar` and the other mod's jar in the same `mods/` folder, or bundle Core Lib
  inside the other mod's jar with `mavenLocal()` + `include "dev.core:core-lib:1.2.0"` (see
  [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md#jar-in-jar-bundling); `include files(...)` does not work in Loom 1.19).
- **Sharing:** GitHub, Modrinth, CurseForge or a Maven repository (for example Modrinth's Maven for published files)
  are only needed when other people download or compile against Core Lib. GitHub releases or Modrinth are enough
  for players to download the jar; other developers need a Maven repository to use Gradle coordinates.

### AI prompt: add a mod's settings to Core Lib

The ready-to-paste prompt is in [`src/AI_PROMPT.md`](src/AI_PROMPT.md). Copy the text block there into the AI coding tool
that works on your mod, replace the two placeholders on the first line (the path to your mod project and the path to
this Core Lib project), and send it. It works for an existing mod and for a new empty folder: it tells the AI to
scaffold a Fabric 1.21.11 project when needed, add Core Lib, register the `corelib` entrypoint and module, guard
mixins and keybinds, and check the feature in game.

## Controls

| Where | Input | Action |
| --- | --- | --- |
| In game | `Right Shift` (default) | Open the Core Lib menu (`corelib:open_menu`, context In game) - the only built-in keybind |
| Chat / commands | `/corelib` | Open the menu |
| Chat / commands | `/corelib toggle <module>` | Toggle a module |
| Chat / commands | `/corelib profile load <name>` | Apply a global profile (`list`, `save` also exist) |
| Chat / commands | `/corelib social add\|remove\|list\|note ...` | Manage the social list |
| All Mods (home) | Click a card (not the switch) | Open the module page |
| All Mods (home) | Right-click a card | Open the module's settings page |
| All Mods (home) | Click the card switch | Enable/disable the module without leaving the grid |
| Sidebar | Click a page row, a module row, All Mods or the brand block | Go to that page, module page or the All Mods grid |
| Sidebar | Click the Discord button | Open the Discord link in the browser (temporary `https://discord.com`) |
| Sidebar | Mouse wheel over the row list | Scroll the rows when the window is too short for all of them |
| All Mods, module pages, Social, Keybinds, linked Changelog | Type in the page search field | Filter cards, settings, teams and people, binds or Modrinth updates |
| Module header | Click All Mods, previous or next | Go back to All Mods or to the previous / next module |
| Module page | Click a control, drag a slider | Change a value |
| Module page | Click a drop-down or picker button to open its popup | Choose an enum, checklist item or edit list entries |
| Module page | Reset button or row reset arrow | Reset the page / reset one setting |
| Colour swatch (module setting, accent, team or default list) | Right-click the swatch | Open the colour editor inside the window |
| Colour editor | Drag the HSV square, hue or alpha bar, type a hex code, or click Reset | Pick a colour; Reset restores its default |
| Any Core Lib screen | Esc with an in-window popup open | Close the popup (the screen stays open) |
| Keybinds | Click a bind button, then press a key or mouse button (with optional modifiers) | Rebind |
| Keybinds | Delete / Backspace while capturing | Unbind |
| Keybinds | Esc while capturing | Cancel capture |
| HUD | Open HUD Editor | Enter the drag editor |
| HUD | Widget Anchor, Scale -/+ (0.05 steps), Visible, Module, Reset | Change one widget's settings from the HUD page |
| HUD editor | Click a widget, then drag it | Select and move it |
| HUD editor | Right panel | Anchor, scale -/+ (0.05 steps), Visible, Module enabled, Reset Position, Done |
| HUD editor | Done or Esc | Save HUD positions and go back to the HUD page |
| Social | Click +, type a team name, click Create | Create a team |
| Social | Right-click a team swatch / click delete | Change a team colour / delete a team |
| Social | Type a name, pick a list or team, click Add | Add a player by name |
| Social | Right-click a default list swatch | Change a default list colour |
| Social | Click Copy / Import | Copy or import teams and people via the clipboard |
| Profiles | Click Save / Apply / Export / Delete, or Import | Manage global and module profiles |
| Appearance | Right-click the accent swatch, or use a slider, dropdown or button | Change accent colour, theme and appearance settings |
| Settings | Click the GUI keybind row | Rebind the Core Lib menu key |
| Minecraft Controls -> Key Binds | Change, Reset or clear **Open Core Lib Menu** (Core Lib category) | Rebind the Core Lib menu key; the Core Lib GUI and keybind file update too |
| Settings | Toggle Enable Notifications, change corner or time, click Show Toast | Enable or disable notifications, place them and test them |
| Toasts | Click a toast | Dismiss it |
| Any Core Lib screen | Esc with no popup open | Stop capture, leave the HUD editor, then close the screen |

## Screenshots

Screenshots are not bundled in this repository yet. Add your own captures to `docs/screenshots/`: the home grid,
a module page (when at least one add-on mod is installed), dropdown and colour editor panels, Keybinds, Social, Profiles,
Appearance, Settings, Changelog, the HUD page and the HUD editor, and the Midnight theme.

## Data files

Everything is stored under `config/corelib/` in the game directory. See the developer guide for the JSON shapes.

| Path | Contents |
| --- | --- |
| `modules.json` | Enabled state, last-used times, auto-disable-on-crash |
| `<module_id>.json` | One config per module (values, schema, color meta) |
| `keybinds.json` | Binds, activation modes, contexts, mirror toggle |
| `changelog.json` | Schema 1: `links` array of Modrinth project page URLs or slugs for the Changelog page |
| `social.json` | Default lists, teams (custom lists), entries, lookup cache, network toggle |
| `profiles/*.json`, `profiles/module/<id>/*.json` | Global and per-module profiles |
| `hud.json` | HUD widget anchors, offsets, scale, visibility |
| `theme.json` | Schema 3: theme preset, glass style (`light`, `dark`, `gray` or `white`), accent and `accent_override`, radius, UI scale, animation speed, font scale |
| `notifications.json` | Schema 1: `enabled`, toast position and default duration |
| `exports/` | Clipboard alternatives: `all-settings.json`, `profile-<name>.txt` |

## Known limitations

- **No modules are shipped by Core Lib.** Core Lib is the API library, host and shared services; every card,
  setting page and feature comes from an add-on mod that registers through the `corelib` entrypoint. With no add-on
  modules installed, All Mods shows "No modules registered". Disabling a module only turns its feature off if your
  mixins and listeners check `CoreLib.isEnabled(...)` / `ModuleGuard` (or the callbacks simply do nothing while
  disabled).
- **The Discord button is temporary.** The blue **Discord** button in the sidebar footer opens
  `https://discord.com` because the project has no server invite yet; set `DISCORD_URL` in `CoreLibScreen` when the
  invite exists.
- **UI was checked in scripted dev-client runs, not by hand.** Earlier temporary input-injection harness runs at
  1600x900 covered the main flows on the 1.1.0 build with the old bundled modules: All Mods, search, Appearance
  with the Color Theme and Glass Style in-window drop-downs, Keybinds, Profiles, Changelog, module pages with
  enum, colour editor and multi-select panels, the Social flow and the HUD page/editor. The harness was removed
  after those runs. The 1.2.0 build has not been clicked through by hand across every screen; see the
  Verification section.
- **Live config reload is poll-based** (about once per second), not a filesystem watcher, and external edits are
  only picked up while the client is running.
- **Unknown config keys are not preserved.** Values unknown to the current builder are ignored and dropped on the
  next save. Renaming a setting needs a migration hook.
- **Team rename** is available in the API (`Social.renameList`) but the Social page only edits team colours and
  creates or deletes teams. Deleting a team moves its members to Neutral. Teams are stored as custom lists in
  `social.json`; there is no per-team icon or per-team setting yet.
- **Used by registration** is in memory only. Mods must call `Social.registerTeamUser` again on each client start
  (for example in a module constructor or the `corelib` entrypoint).
- **Social name lookup** needs the Mojang API. Offline or with lookups disabled, only names of players currently
  visible in the online player list, the tab list or the 24-hour cache can be resolved; 16-character name rule
  applies. Teams are assigned in the UI or with the `/corelib social add <name> <list>` command.
- **Config list / multi-select popups** do not have their own scrollbar; very long lists are clipped (the config
  list itself can still be edited through the API).
- **Vanilla Controls mirroring** registers one vanilla `KeyMapping` per Core Lib bind in the **Core Lib** category.
  A bind registered after Minecraft has started gets no Controls row. Vanilla has no API to unregister a
  `KeyMapping`, so the rows stay in Controls for the session (shown as Not Bound while mirroring is off). Minecraft
  Controls can only store one key per action: a Core Lib bind with modifiers (Ctrl+G) shows its main key there, and
  rebinding it in Controls removes the modifiers. Keys that clash with vanilla actions are allowed and flagged
  (amber **Conflict** chip or warning icon in Core Lib, yellow mark in Controls), the same way Minecraft flags
  conflicting vanilla keys; Core Lib does not unbind the other action.
- **UI text and layout allocate small temporaries per frame**, such as formatted slider numbers, hex colour text
  and wrapped card descriptions. Module state checks (`isEnabled`) and HUD widget positions are allocation-free.
- **Dear ImGui version is pinned to imgui-java 1.90.0** for Minecraft 1.21.11 / LWJGL 3.3.3 compatibility. That
  version has no runtime font scaling, so Poppins is baked into 21 fixed sizes (10 to 52 px) and the UI picks the
  nearest baked size for each text style. Upgrading imgui-java needs a newer LWJGL or a compatibility check first.
- **The ImGui overlay needs OpenGL.** Core Lib uses three client mixins (`GameRenderer` to draw the overlay after
  the frame, `TitleScreen` to warm it when the title screen opens and `Minecraft` to release it on shutdown). The
  warm-up registers the baked fonts, compiles the shaders and builds and uploads the font atlas once; the dev
  runs logged 65 to 110 ms for each of its two steps on the title screen. A slow machine can show a short hitch
  while the title screen appears instead of at the first menu open.
  If ImGui initialization fails, the overlay is disabled once with a log warning and the rest of Core Lib keeps
  working.
- **Profile browsing and live reload polling** read small files on the client thread (the profile list, profile
  JSON when applying, and one timestamp check per module config per second). Profile saves, file export/import in
  the Profiles page, and all config, keybind, social, HUD, theme and notification saves run on the IO thread.
- **UI scale and font scale** apply to Core Lib screens and toasts only; the vanilla HUD and other mods' screens
  are untouched. The screen clamps its own scale to stay usable in small windows; long pages scroll with the mouse
  wheel and show a scrollbar at the right edge. Sidebar brand, row and group-label text is capped so a **Font
  Scale** above 100 % does not overflow the compact rows.
- **Mod Menu** is optional at runtime; its config buttons only appear when Mod Menu is installed. The dev run
  includes it through `modLocalRuntime` (see Build) so the buttons can be tested; the release jar does not bundle
  it.
- **Theme presets** are the 11 built in palettes with four glass styles; custom presets are not supported.
  Applying a preset also adopts its accent, radius and animation speed; the glass style, accent, radius, scales
  and animation speed are then saved on top of the selected preset.
- **HUD editor**: text widgets size themselves from their current text; custom widgets use their declared width and
  height. A widget whose module is disabled is shown with its label in the editor but cannot be previewed live.
  Widgets registered with the same default position overlap until the player drags them apart.
- **Gradle needs JDK 25 to run** (Fabric Loom 1.19), even though the mod targets Java 21. Use the project-qualified
  task path `./gradlew :runClient`.
- **No automated tests** are included. See the Verification section for the checks made on this version.
- **Single contributor metadata:** `authors` in `fabric.mod.json` lists "Core Lib Contributors"; change it to your
  name before publishing.

## Verification

Checked on 28 Dec 2026 with JDK 25 and the Java 21 toolchain:

- `./gradlew build` completes successfully and writes `build/libs/core-lib-1.2.0.jar` (8,122,186 bytes) and
  `core-lib-1.2.0-sources.jar`. There is no example add-on project in the build.
- The jar passes `unzip -t`, has `Fabric-Mapping-Namespace: intermediary` in `META-INF/MANIFEST.MF`, 183 entries,
  the five nested imgui jars under `META-INF/jars`, the Poppins fonts and the three client mixins, and no example
  classes.
- `./gradlew publishToMavenLocal` completes successfully and updates `~/.m2/repository/dev/core/core-lib/1.2.0/`
  (remapped jar, sources jar and a POM with no external dependencies).
- `./gradlew :runClient` starts Core Lib alone with Mod Menu 17.0.1 loaded. The log shows
  `Core Lib ready: 0 modules, 0 configs, 1 keybinds, 0 HUD widgets` and no `corelib` entrypoint from another mod.
- A throwaway separate mod (built in a temp folder outside the repository, then removed) checked the documented
  setup: `modImplementation files("libs/core-lib-1.2.0.jar")` compiled and built. With `mavenLocal()` +
  `modImplementation "dev.core:core-lib:1.2.0"` + `include "dev.core:core-lib:1.2.0"`, the mod jar nested
  `META-INF/jars/core-lib-1.2.0.jar`. Its `./gradlew runClient` first crashed with `NoClassDefFoundError:
  imgui/glfw/ImGuiImplGlfw` because Loom dev runs do not load nested jars; after adding the `runtimeOnly` ImGui lines
  now in the guide, the client loaded `testmod 1.0.0` and logged `The corelib entrypoint of 'testmod'
  registered 1 module(s)`, `Core Lib ready: 1 modules, 1 configs, 1 keybinds, 0 HUD widgets` and `Dear ImGui overlay
  ready (imgui-java 1.90.0, 63 baked fonts, ...)`. `include files("libs/core-lib-1.2.0.jar")` failed in Loom's
  `processIncludeJars` ("not a module component").
- Keybind sync was checked with a throwaway add-on mod (`keytest`, built in a temp folder outside the repository,
  then removed) that ran scripted checks in `./gradlew runClient`: the mirror rows appeared in
  `options.keyMappings` in a Core Lib category (`key.corelib.open_menu` with Right Shift as its default and Reset
  key, plus the add-on config keybind and a standalone bind); a key set on the Core Lib side updated its mirror at
  once and was written to `options.txt`; `E` (Inventory) was flagged as a vanilla conflict and an unused key was
  not; simulated Minecraft Controls changes (rebind, Reset, clear to Not Bound) reached the Core Lib bind, the
  add-on config value, `keybinds.json` and the module config file; binding again on the Core Lib side after a clear
  updated the mirror and `options.txt`; across restarts both sides stayed on the same key; turning mirroring off set
  the mirror to Not Bound while Core Lib rebinds still worked, turning it on pushed the current key back, and a
  stale `options.txt` key was replaced by the saved Core Lib key on startup. All 55 scripted checks passed; a
  later small cleanup in `KeybindManagerImpl` (shared mirror loop, guard against registering after Minecraft has
  started, warning logs) was compiled and rebuilt with `./gradlew build publishToMavenLocal` but not replayed.
- Not checked live: the All Mods cards and other screens in a running client, clicking the Mod Menu Config button
  for an add-on mod, and clicking the keybind pills in the Core Lib window or the rows in Minecraft Controls (the
  sync checks called the same bind and mirror methods those screens use), including the new Conflict markings. The
  automated test source set is empty.

## Documentation

- [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md) - Gradle dependency, add-on project template, registration, settings,
  mixin guards, keybinds, teams and social API, conversion checklist, data formats, pitfalls.
- API Javadoc: run `./gradlew javadoc` or open the `dev.core.api` sources.

## License

CC0 1.0 Universal (see [LICENSE](LICENSE)).

Third-party components:

- **Dear ImGui** - MIT License (https://github.com/ocornut/imgui).
- **imgui-java** (binding, LWJGL3 backend, natives) version 1.90.0 - Apache License 2.0
  (https://github.com/spair/imgui-java).
- **Poppins** font files in `src/main/resources/assets/core-lib/fonts/` - SIL Open Font License 1.1; the license text
  is in `assets/core-lib/fonts/OFL.txt`.
