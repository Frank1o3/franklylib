# UI animations

Animations are optional; widgets without `.animation(...)` use their normal rendering.

Define a preset at `assets/<namespace>/ui_animations/<name>.json`, then pass its ID to
the widget builder with `.animation(Identifier.fromNamespaceAndPath("<namespace>", "<name>"))`.

```json
{
  "duration_ms": 120,
  "easing": "out_quad",
  "states": {
    "idle": { "scale": 1.0, "alpha": 1.0 },
    "hover": { "translate_y": -1.0, "scale": 1.035 },
    "disabled": { "alpha": 0.65 }
  }
}
```

Supported states are `idle`, `hover`, and `disabled`. Each state accepts
`translate_x`, `translate_y`, `scale`, and `alpha`; omitted values use the identity
transform. `duration_ms` defaults to `120`. Supported easing names are `linear`,
`in_quad`, `out_quad`, and `in_out_quad`.

Current widget support: `FranklyButton`, `FranklySlider`, `FranklyNumberInput`, and
`FranklyDropdown`. Dropdowns animate their trigger like a button and independently
ease their popup open/closed with a clipped fade and depth shadow.

## Asset location

`FranklyUiAnimations.setResourceDirectory("my_mod/ui_animations")` changes the path
scanned below every `assets/<namespace>` root on the next resource reload. Set it during
client initialization before the first resource reload. Resource packs can override an
animation by providing the same namespace and path.
