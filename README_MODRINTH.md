# FranklyLib

FranklyLib is a small Fabric toolkit for mods that need an in-game interface, custom mesh rendering, or JSON-backed settings. It has no gameplay content of its own; install it when another mod lists it as a dependency.

## What it gives modders

- **GUI widgets:** buttons, sliders, dropdowns, checkboxes, text and number inputs, tabs, scroll panels, tooltips, and entity previews.
- **Mesh tools:** primitive mesh builders, per-frame deformation, normal generation, geometry submission, and helpers for attaching meshes to humanoid model parts.
- **JSON configuration:** annotated classes and records, numeric ranges, aliases for renamed fields, nested groups, autosaving, and reload detection.
- **Resource-pack styling:** JSON UI styles and animations that a mod can provide or let resource packs override.

The GUI and rendering packages are client-only. Mesh data and the config engine can also be used from common code. FranklyLib does not sync config over the network; each mod chooses how its settings are shared.

## Install

FranklyLib currently targets **Minecraft 26.3 on Fabric** and requires Fabric Loader 0.20.1 or newer, Fabric API 0.168.0 or newer, and Java 25 or newer. Add it to the same `mods` folder as any mod that depends on it.

## Using the library in a mod

Add the GitHub Pages Maven repository and a FranklyLib dependency to your Loom project:

```gradle
repositories {
    maven { url = "https://frank1o3.github.io/franklylib/" }
}

dependencies {
    modImplementation "com.frank1o3.franklylib:franklylib:1.2.10"
}
```

Use a published FranklyLib version compatible with your Minecraft version. The guides include working examples:

- [GUI widgets](https://github.com/Frank1o3/franklylib/blob/main/docs/gui-widgets.md)
- [Mesh and rendering API](https://github.com/Frank1o3/franklylib/blob/main/docs/mesh-api.md)
- [Config engine](https://github.com/Frank1o3/franklylib/blob/main/docs/config-engine.md)
- [UI styles](https://github.com/Frank1o3/franklylib/blob/main/docs/ui-styles.md) and [animations](https://github.com/Frank1o3/franklylib/blob/main/docs/ui-animations.md)

FranklyLib is licensed under the [BSD 3-Clause License](https://github.com/Frank1o3/franklylib/blob/main/LICENSE). Source and issue tracking are on [GitHub](https://github.com/Frank1o3/franklylib).
