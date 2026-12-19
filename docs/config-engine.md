# Config Engine

The config engine lives in `com.frank1o3.franklylib.config` and is common-side: it
can be used for a dedicated-server config, a client config, or one holder on each
side. It stores one annotated Java object in one JSON file and deliberately does
not provide networking or decide which side is authoritative. Your mod owns that.

The main entry point is `FranklyConfigHolder<T>`. It creates the file with defaults
on first run, preserves valid values when individual JSON entries are missing or
invalid, can save changes automatically, and can pick up external edits safely.

---

## Basic setup

Create a plain mutable class and mark every persisted field with `@ConfigEntry`.
Public, non-final fields are the simplest option.

```java
import com.frank1o3.franklylib.config.ConfigEntry;
import com.frank1o3.franklylib.config.FranklyConfigHolder;
import com.frank1o3.franklylib.config.Range;
import net.fabricmc.loader.api.FabricLoader;

public final class MyConfig {
    @ConfigEntry(comment = "Whether the feature is enabled")
    public boolean enabled = true;

    @ConfigEntry
    @Range(min = 0.25, max = 16.0)
    public double scale = 1.0;
}

FranklyConfigHolder<MyConfig> config = FranklyConfigHolder
        .builder(MyConfig.class, MyConfig::new)
        .path(FabricLoader.getInstance().getConfigDir().resolve("mymod.json"))
        .autosaveTicks(20 * 60 * 5)
        .staleCheckTicks(20 * 10)
        .build();
```

`build()` reads an existing file immediately. If the file is absent, it uses the
value produced by `MyConfig::new` and writes it to disk. Keep the holder for the
whole lifetime of the relevant side; do not rebuild it every tick or every screen
open.

The above produces JSON similar to:

```json
{
  "_franklylib_schema_version": 0,
  "enabled": true,
  "scale": 1.0
}
```

`comment` is schema metadata for tools such as a future config screen. JSON itself
does not support comments, so it is not written into the file.

---

## Schema migrations

Set a schema version when changing the shape or meaning of persisted JSON. Files
without version metadata are treated as version `0`. Register a migration for
each step needed to reach the current version; each step receives a copy of the
JSON object and returns the transformed object:

```java
FranklyConfigHolder<MyConfig> config = FranklyConfigHolder
        .builder(MyConfig.class, MyConfig::new)
        .path(configPath)
        .schemaVersion(2)
        .migration(new ConfigMigration() {
            @Override public int fromVersion() { return 0; }
            @Override public int toVersion() { return 1; }

            @Override
            public JsonObject migrate(JsonObject previous) {
                previous.add("max_scale", previous.remove("scale"));
                return previous;
            }
        })
        .migration(new ConfigMigration() {
            @Override public int fromVersion() { return 1; }
            @Override public int toVersion() { return 2; }

            @Override
            public JsonObject migrate(JsonObject previous) {
                // Transform the version-1 JSON into version 2.
                return previous;
            }
        })
        .build();
```

Migrations must advance versions, and the registered steps must form a complete
chain from the file's version to the configured schema version. Before running
the chain, the engine saves the original file beside it as
`<filename>.pre-v<version>.bak` (adding a numeric suffix if that backup already
exists). Once all steps and validation succeed, the migrated config is
atomically saved with the current version. A failed migration leaves the source
file untouched and retains its backup.

`@ConfigAlias` remains useful for simple entry renames that do not need a schema
version transition. The metadata key `_franklylib_schema_version` is reserved
and cannot be used as an entry ID or alias. If a config file has a version newer
than the running mod supports, holder construction and writes refuse to replace
it; reloads keep the current in-memory config instead. This prevents an older
mod from silently erasing newer settings.

---

## Configuration scopes

Declare the intended ownership or use of a holder with `scope(...)`:

```java
FranklyConfigHolder<ClientConfig> config = FranklyConfigHolder
        .builder(ClientConfig.class, ClientConfig::new)
        .path(configPath)
        .scope(ConfigScope.CLIENT)
        .build();
```

Available scopes are `CLIENT`, `SERVER`, `COMMON`, `WORLD`, and `PROFILE`.
`COMMON` is the default. Scope is descriptive metadata available from
`holder.scope()`; it does not choose a path, synchronize data, or determine
authority. The mod remains responsible for storage location and any networking.

---

## Reading, changing, and lifecycle

Read the current value with `get()`:

```java
if (config.get().enabled) {
    applyScale(config.get().scale);
}
```

Make every change through `update(...)`. It marks the holder dirty so autosave can
write it, and works for both mutable classes and records:

```java
config.update(current -> {
    current.enabled = false;
    current.scale = 1.5;
    return current;
});
```

The holder validates an update before committing it. `@Range` values are clamped;
other invalid annotated values reject the whole update, restore the previous
configuration, and throw `ConfigValidationException` with a structured
`ConfigValidationResult`. Invalid updates do not advance the dirty revision.
`lastValidationResult()` exposes the most recent validation outcome.

Call `tick()` once per game tick on the side that owns the holder. It drives both
autosave and optional external-file checks. On that side's shutdown, call
`flushAndClose()` to write pending changes and stop its background I/O executor.

```java
// Register these with your mod's own client or server lifecycle/tick events.
config.tick();

// At shutdown:
config.flushAndClose();
```

Use `saveIfDirty()` to queue an asynchronous save, `saveAsync()` when the caller
needs a `CompletableFuture` for its result, and `save()` for a synchronous write.
Failed writes leave the holder dirty; asynchronous failures complete their future
exceptionally, while `lastPersistenceError()` and `lastSuccessfulSave()` expose
the latest persistence status. `isDirty()`, `currentRevision()`,
`persistedRevision()`, and `isSavePending()` expose unsaved and queued state;
`lastSuccessfulExternalReload()` and `isClosed()` expose reload and lifecycle state.
Pending state includes queued as well as active asynchronous writes.

The holder writes a temporary file beside the target and atomically replaces the
target when the filesystem supports it. It falls back to a normal replacement only
when atomic moves are unsupported. Temporary files are cleaned up after failed
writes. External changes are detected by content hash, so edits are not missed when
the filesystem timestamp resolution is coarse. Dirty configuration and pending
writes take precedence over external changes. `forceReload()` explicitly discards
dirty memory state and invalidates queued save snapshots; an already-running write
finishes before the reload reads the file.

`onSave(...)` and `onReload(...)` register callbacks that receive the saved or
reloaded value. Reload callbacks run on the calling thread. Save callbacks use the
executor supplied with `callbackExecutor(...)`; by default they run on the thread
performing the save. Supply a client- or server-thread executor if listeners need
to access Minecraft state.

When the file changes outside the game, `tick()` checks it after the configured
`staleCheckTicks` interval. Unsaved in-memory changes and pending saves win over
external edits, so a save cannot be silently replaced by an older external state.

---

## Entries and supported values

Every persisted member needs `@ConfigEntry`. If `id` is not specified, the Java
member name becomes the JSON key.

```java
@ConfigEntry(id = "max_scale", comment = "Maximum permitted scale")
@ConfigAlias({ "maximumScale", "scaleLimit" })
@Range(min = 0.25, max = 16.0)
public double maxScale = 4.0;
```

| Annotation | Purpose |
| --- | --- |
| `@ConfigEntry` | Marks a member for persistence. `id` changes its JSON key; `comment` supplies tool-facing documentation. |
| `@ConfigEntry(sync = true)` | Explicitly allows an entry in server-to-client sync snapshots; defaults to false. |
| `@ConfigAlias` | Lists old JSON keys to read after the current `id`, allowing a field rename without losing existing values. New saves use only the current key. |
| `@Range` | Sets inclusive numeric bounds; out-of-range values are clamped on load and update. NaN is rejected. Infinite values require a finite range bound. |
| `@StringLength` | Sets inclusive string-length bounds measured in Unicode code points; can constrain string elements in containers. |
| `@Matches` | Requires strings to fully match a regular expression; can constrain string elements in containers. |
| `@Size` | Sets inclusive element-count bounds for collections, maps, and arrays. |
| `@AllowedValues` | Restricts string or enum values, including such values in containers, to the listed values or enum names. |

Built-in value handlers support `double`, `float`, `int`, `long`, `byte`, `short`,
`char`, `boolean`, `String`, their boxed forms, enums, Minecraft `Identifier`,
`UUID`, and `Path`. Enums are stored by their constant name; identifiers are stored
as strings such as `"minecraft:stone"`.

Generic values are handled recursively: `Optional<T>`, arrays (including primitive
arrays), collections such as `List<T>`, `Set<T>`, and `Queue<T>`, and maps such as
`Map<K, V>` can contain other supported or nested config values. Interface
collections/maps are read into standard mutable implementations (`ArrayList`,
`LinkedHashSet`, `LinkedList`, `LinkedHashMap`, or sorted variants); concrete types
need an accessible no-argument constructor. Map keys are stored as JSON object
property strings, so their handlers must produce JSON primitives. Built-in numeric
and boolean map keys are parsed back to their declared types.

Declare complete generic types: raw collections/maps, wildcards, and unresolved
type variables are rejected during schema construction. In particular, config
classes with unresolved generic fields are not supported. For a custom
parameterized value, register its handler with a `ConfigTypeToken` before building
the holder:

```java
ConfigValueHandlers.register(new ConfigTypeToken<Box<String>>() {}, boxStringHandler);
```

`ConfigTypeToken` captures the full type, unlike the `Class` registration overload,
which registers a non-parameterized type.

An unsupported field type is treated as a nested config group when its own class has
`@ConfigEntry` members:

```java
public final class MyConfig {
    @ConfigEntry
    public DisplayConfig display = new DisplayConfig();
}

public final class DisplayConfig {
    @ConfigEntry public boolean showOverlay = true;
    @ConfigEntry @Range(min = 0.5, max = 4.0) public float opacity = 1.0f;
}
```

Nested groups are serialized as JSON objects. Circular nesting is rejected when the
schema is built.

For another leaf type, register a `ConfigValueHandler<T>` before building a holder
that uses it:

```java
ConfigValueHandlers.register(MyValue.class, new ConfigValueHandler<>() {
    @Override
    public JsonElement toJson(MyValue value) { /* return JSON */ }

    @Override
    public MyValue fromJson(JsonElement json) {
        if (!isValid(json)) {
            throw new ConfigValueException("Expected a valid MyValue");
        }
        return parse(json);
    }

    @Override
    public MyValue clamp(MyValue value, ConfigFieldEntry entry) { return value; }
});
```

`fromJson` should throw `ConfigValueException` for invalid data. The engine treats
that entry as invalid, logs a warning, and retains its previous/default value rather
than discarding the whole config file.

---

## Private fields and records

The engine can reflectively use private fields. If a matching getter and setter are
present, it uses them; otherwise it reads and writes the field directly. Supported
getter names are `getName()`, `isName()`, and `name()`; the setter must be
`setName(value)`.

Records are also supported. Annotate their components and return a replacement value
from `update(...)`:

```java
public record ClientConfig(
        @ConfigEntry boolean showOverlay,
        @ConfigEntry @Range(min = 0.5, max = 4.0) float opacity) {}

config.update(old -> new ClientConfig(false, old.opacity()));
```

For a record, all persisted constructor components should be annotated. The engine
uses its canonical constructor when it reloads the JSON file.

---

## Validation and failure behavior

Validation happens per entry. A malformed `scale` value does not prevent a valid
`enabled` value from loading: the invalid entry remains at its previous value and a
warning is logged. A completely unparsable file leaves the in-memory config alone.
The same field constraints apply on external reload. Invalid field values fall back
to the previous value (or the config default on first load), while numeric ranges
are clamped and reported.

Use a whole-config validator for conditional and cross-field rules. It can reject
an update or return a corrected configuration:

```java
FranklyConfigHolder<ScaleConfig> config = FranklyConfigHolder
        .builder(ScaleConfig.class, ScaleConfig::new)
        .path(configPath)
        .validator(value -> value.minimumScale <= value.maximumScale
                ? ConfigValidationResult.valid(value)
                : ConfigValidationResult.rejected(value, "minimumScale", value.minimumScale,
                        "minimumScale must not exceed maximumScale"))
        .build();
```

`ConfigValidator<T>` receives the complete config, so it can implement conditional
and cross-field checks without coupling them to a serializer. It may return
`ConfigValidationResult.normalized(...)` when it corrected a value. A rejected
update restores the prior config and throws; a rejected file load or external
reload keeps the previous valid instance. Route UI and network changes through
`update(...)` so validation runs; direct mutation through `get()` cannot be
intercepted.

`ConfigSchema.validate(candidate, fallback)` exposes field validation and range
normalization for detached values, including values received from a network layer.
It normalizes the candidate instance in place and returns issues containing the
field path, invalid value, action, message, and corrected value. Nested groups and
container elements are validated recursively. Null reference values remain
allowed unless a custom validator disallows them.

`ConfigSchemaException` indicates a setup mistake that the mod author must fix, such
as an empty schema, cyclic nested groups, or an unhandled field type. It is raised
while the holder is built rather than hidden at runtime.

---

## Presentation metadata and widget providers

Presentation metadata is exposed on `ConfigFieldEntry` but is not written to the
config JSON. Names, descriptions, and tooltips are translation keys; categories
and order are hints for screens:

```java
@ConfigEntry(
        id = "dampening",
        displayName = "mymod.settings.dampening",
        description = "mymod.settings.dampening.description",
        category = "physics",
        subcategory = "movement",
        order = 12,
        widget = "mymod:slider",
        tooltip = "mymod.settings.dampening.tooltip",
        unit = "blocks",
        restartRequired = true)
@Range(min = 0.0, max = 10.0)
public double dampening = 2.0;
```

An empty display name falls back to the entry's JSON id. `comment` remains
available for existing integrations. Mark an entry `readOnly = true` to make
the default provider render it as a value rather than an editor.

The client-side `ConfigWidgetProviderRegistry` supplies default providers for
booleans, common numeric types, strings, identifiers, and enums. It also
provides editors for `Optional<T>`, collections `List<T>` and `Set<T>`, and
`Map<String, T>` when `T` is one of those supported scalar types. A preferred
`widget` id takes precedence over type selection. Register a provider for
specialized values or composite editors:

```java
ConfigWidgetProviderRegistry.registerWidget("mymod:slider", context ->
        MySlider.builder()
                .bounds(context.x(), context.y(), context.width(), context.height())
                .initialValue((Number) context.value())
                .onChanged(value -> context.onChanged().accept(value))
                .build());
```

Type-specific providers can be registered or explicitly replaced with
`registerType(...)` and `replaceType(...)`. Other collection element types,
other map key types, non-scalar optionals, and nested groups without leaf fields
need custom providers. Unsupported entries are shown as non-editable rows
rather than silently omitted.

Open the generated editor directly when you do not need a custom screen:

```java
minecraft.setScreen(new ConfigEditorScreen<>(
        Component.literal("My Mod Settings"),
        minecraft.screen,
        configHolder));
```

`ConfigEditorScreen` groups entries by category and subcategory, displays
descriptions/tooltips and restart-required markers, and uses the widget-provider
registry. Edits remain in a detached draft until **Apply**; **Discard** and
closing the screen drop the draft. Editable entries and categories have
**Reset** buttons that restore their defaults in the draft. A status indicator
shows whether edits are pending. The screen reports validation failures and
does not apply invalid values.

For a custom screen, `holder.beginEdit()` returns a `ConfigEditSession<T>`.
It exposes flattened nested entry paths, draft `value(...)`/`set(...)`,
`validate()`, `reset(path)`, `apply()`, and `discard()`. Applying revalidates
and rejects stale drafts if the holder changed while editing.

---

## Optional configuration synchronization

Synchronization is explicit and server-authoritative. Mark only fields that may
be disclosed to clients:

```java
public final class ServerConfig {
    @ConfigEntry(sync = true)
    @Range(min = 1, max = 16)
    public int featureLevel = 4;

    @ConfigEntry
    public String serverSecret = "not sent";
}
```

Register the server holder with a stable config ID. The optional predicate
controls which players may read it:

```java
ConfigSync.registerCommon(); // In the mod's common initializer
Identifier configId = Identifier.fromNamespaceAndPath("mymod", "settings");
ConfigSync.registerServerConfig(configId, serverConfig, player -> true);
```

On the client, register a local holder using the matching schema and handle its
validated snapshot. Request it when appropriate, such as after joining a world:

```java
ConfigSyncClient.register(); // In the mod's client initializer
ConfigSyncClient.registerConfig(configId, clientConfig, result -> {
    if (result.status() == ConfigSyncStatus.SYNCHRONIZED && result.config() != null) {
        applyRuntimeSettings(result.config());
    }
});
ConfigSyncClient.request(configId);
```

Call `ConfigSync.send(player, configId)` on the server thread to deliver a later
update. Delivery is not automatic. Nested groups can opt in individual nested
entries; marking the group entry itself with `sync = true` includes the whole
group. Requests are rate-limited and include only the config ID and schema
version—clients cannot submit settings through this protocol. The server checks
read permission and exact schema-version compatibility. The client validates
received fields locally; invalid, incompatible, denied, unknown, and rate-limited
responses are reported through `ConfigSyncResult`.

The client callback receives a validated copy. It does not mutate or persist the
client holder, so server values cannot accidentally overwrite local preferences.
The mod decides how to apply or clear runtime overrides. Payloads are limited to
262,144 JSON characters. Call `ConfigSync.registerCommon()` from the mod's common initializer and
`ConfigSyncClient.register()` from its client initializer when using this
feature. FranklyLib does not register networking payloads for mods that do not
opt in.
