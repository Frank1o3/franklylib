# FranklyLib

FranklyLib is a Fabric library for mods that need custom interfaces, triangle meshes, or JSON configuration. It provides a client-side widget toolkit, common-side mesh and configuration APIs, and optional resource-pack driven UI styles and animations. It has no gameplay content of its own.

## Requirements

- Minecraft 26.4.1
- Fabric Loader 0.20.1 or newer
- Fabric API 0.170.0+26.4.1 or newer
- Java 25 or newer

## For players

FranklyLib is required by mods that use its APIs. Install it alongside any mod that lists it as a dependency. Downloads are available from [GitHub Releases](https://github.com/Frank1o3/franklylib/releases).

## For mod developers

Add the GitHub Pages Maven repository and the FranklyLib dependency to your Loom project:

```gradle
repositories {
    maven { url = 'https://frank1o3.github.io/franklylib/' }
}

dependencies {
    implementation "com.frank1o3.franklylib:franklylib:${franklylib_version}"
}
```

Set `franklylib_version` to a published release.

The Maven workflow publishes after a successful build on the default branch; it can also be started manually from the repository's **Actions** tab. To publish GitHub Pages, set **Settings → Pages → Build and deployment → Source** to **GitHub Actions**. To build the repository locally, run `./gradlew publishMavenJavaPublicationToLocalRepoRepository`; output is written to `build/repo`.

## APIs

- **GUI widgets:** buttons, sliders with configurable right-click reset values, dropdowns, text and number inputs, checkboxes, tab bars, scroll panels, and entity previews. Styles support RGB/RGBA functions and named colours; eight-digit hex preserves the existing ARGB order. See the [widget guide](https://github.com/Frank1o3/franklylib/blob/main/docs/gui-widgets.md).
- **Meshes:** primitive and custom triangle meshes, vertex deformation, and rendering helpers. See the [mesh guide](https://github.com/Frank1o3/franklylib/blob/main/docs/mesh-api.md).
- **Configuration:** annotated Java objects stored as JSON, with validation, autosaving, nested groups, and reload detection. See the [config guide](https://github.com/Frank1o3/franklylib/blob/main/docs/config-engine.md).
- **UI styles and animations:** optional JSON assets that can be overridden by resource packs. Hex colors preserve the existing ARGB order for eight-digit values; CSS `rgba()` is available for alpha-last notation. See the [style guide](https://github.com/Frank1o3/franklylib/blob/main/docs/ui-styles.md) and [animation guide](https://github.com/Frank1o3/franklylib/blob/main/docs/ui-animations.md).

All GUI and rendering classes are client-only. Mesh data and the configuration engine can be used on either side. FranklyLib does not provide packet synchronization; each mod decides how its own state is shared.

## License

FranklyLib is licensed under the [BSD 3-Clause License](https://github.com/Frank1o3/franklylib/blob/main/LICENSE).
