# UI styles

FranklyLib UI styles are small, resource-pack-driven JSON skins. They control colors,
content padding, and a square, rounded, or absent border; layout and widget behavior
remain in code.

Put a style at `assets/<namespace>/ui_styles/<name>.json`, then opt a widget in with
`.style(Identifier.fromNamespaceAndPath("<namespace>", "<name>"))`. The file path is
the style ID, so `assets/example/ui_styles/menu/primary.json` is `example:menu/primary`.

```json
{
  "padding": 4,
  "border": { "type": "rounded", "radius": 4, "width": 1 },
  "colors": {
    "background": "#CC1A1A2E",
    "hover_background": "#DD272743",
    "disabled_background": "#99202030",
    "border": "#FF3A3A5E",
    "text": "#FFFFFFFF",
    "disabled_text": "#FF888899",
    "accent": "#FF7A9CFF",
    "selected_background": "#887A9CFF"
  }
}
```

Colors accept `#RGB`, `#RGBA`, `#RRGGBB`, legacy `#AARRGGBB`, CSS `rgb()`/`rgba()`,
named colours, or an integer ARGB value. Eight-digit hex remains `#AARRGGBB` for
compatibility; use `rgba()` when specifying CSS-style alpha-last colors. Omitting a property uses the library default.
`border.type` is `square`, `rounded`, or `none`; `radius` and
`width` are pixels.
`colors.selected_background` controls the selected row color in dropdown lists; when
omitted, FranklyLib derives a translucent version of the accent color.

`FranklyButton`, `FranklySlider`, `FranklyCheckbox`, `FranklyTextBox`, `FranklyInputBox`,
`FranklyNumberInput`, `FranklyDropdown`, and `FranklyTabBar` expose `.style(...)`. A `BaseFranklyScreen` subclass can call
`setUiStyle(...)` from its constructor. `FranklyScrollPanel.create(...).style(...)`,
`FranklyEntityPreviewWidget.builder().style(...)`, and
`FranklyTooltipUtils.drawTooltip(..., style)` cover the remaining built-in UI pieces.
FranklyLib ships `franklylib:default`, `franklylib:rounded`, and `franklylib:tooltip`
styles. Resource packs can replace any of these by supplying the same style ID.

Widgets and styles also support `z_index` (or `zIndex`) as an integer. Higher values
draw later and receive pointer input first; ordinary widgets default to `0`. Open
dropdown popups temporarily use their base z-index plus one. `BaseFranklyScreen`
routes hover state and input to the topmost hovered widget so covered widgets do not
animate or consume pointer actions.

Sliders can opt into a translatable tooltip with `.tooltip(Component.translatable("key"))`.
`BaseFranklyScreen` draws the tooltip for the topmost hovered widget after its controls,
so it stays above dropdowns and other widgets. The default tooltip uses
`franklylib:tooltip`, which resource packs can replace like any other UI style.

To place style files elsewhere below assets, call
`FranklyUiStyles.setResourceDirectory("my_mod/ui_styles")` in client initialisation
before resource packs load. Resource packs can use the exact same namespace and path
to replace a mod's style.

## Themes, tokens, variants, and states

A style can extend another namespaced style ID. Child values override inherited
values; nested component definitions merge recursively. `tokens` may be flat or
nested, and string values beginning with `$` reference a token. Token references
can be chained:

```json
{
  "extends": "franklylib:default",
  "tokens": {
    "surface": "#CC1A1A2E",
    "accent": "#FF7A9CFF",
    "text": "#FFFFFFFF",
    "spacing": { "small": 4, "medium": 8 }
  },
  "padding": "$spacing.small",
  "colors": {
    "background": "$surface",
    "accent": "$accent",
    "text": "$text"
  },
  "components": {
    "button": {
      "background": "$surface",
      "text": "$text",
      "variants": {
        "primary": { "background": "$accent" },
        "secondary": { "background": "$surface" }
      },
      "states": {
        "hover": { "hover_background": "$accent" },
        "disabled": { "disabled_text": "#FF888899" }
      }
    }
  }
}
```

Select a variant with `.style(themeId).variant("primary")` on
`FranklyButton`, `FranklyCheckbox`, `FranklyInputBox`, `FranklyNumberInput`,
`FranklyDropdown`, `FranklySlider`, `FranklyTextBox`, `FranklyTabBar`,
`FranklyScrollPanel`, and `FranklyEntityPreviewWidget`. Their component IDs are
`button`, `checkbox`, `input`, `number_input`, `dropdown`, `slider`, `text_box`,
`tab_bar`, `scroll_panel`, and `entity_preview`. `BaseFranklyScreen` accepts a
variant through `setUiStyle(themeId, "primary")`, using the `screen` component;
`FranklyTooltipUtils.drawTooltip(..., themeId, "primary")` uses `tooltip`.

Interactive widgets apply `idle`, `hover`, `focused`, and `disabled` states.
Checkboxes and tab bars also resolve `selected`; dropdowns resolve `expanded`.
Custom widgets can resolve styles for any `FranklyUiStyles.ComponentState` through
`FranklyUiStyles.resolveComponent(themeId, component, variant, state, fallback)`.
Circular theme inheritance, missing parents, circular or unknown token references,
and invalid component definitions are logged and excluded during resource reload;
requesting an unknown component variant throws an `IllegalArgumentException`.

## Declarative layout containers

`FranklyLayoutContainer` arranges widgets in vertical, horizontal, and fixed-column
grid layouts. Containers support nested layouts, padding, spacing, child margins,
cross-axis alignment, main-axis justification, and fixed, wrapped, or weighted
dimensions:

```java
FranklyLayoutContainer row = FranklyLayoutContainer.horizontal(x, y, width, height)
        .padding(8)
        .spacing(6)
        .alignItems(FranklyLayoutContainer.Alignment.CENTER)
        .add(nameInput,
                FranklyLayoutContainer.Dimension.flex(1, 80, 320),
                FranklyLayoutContainer.Dimension.wrap())
        .add(resetButton,
                FranklyLayoutContainer.Dimension.fixed(72),
                FranklyLayoutContainer.Dimension.wrap(),
                2);
row.arrange();
```

Use `Dimension.fill()` for an equal-weight flexible size or
`Dimension.flex(weight, min, max)` to control the weight and bounds. `measure()`
reports the preferred content size. A child layout is arranged recursively when its
parent is arranged. Layout is cached until the container is changed; call `invalidate()`
after changing a widget's preferred size externally, and `setBounds(...)` after
resizing the available area. The existing `FranklyLayout` cursor remains available for
simple one-off vertical forms. Containers do not clip overflowing children; use a
`FranklyScrollPanel` when the content needs scrolling.
