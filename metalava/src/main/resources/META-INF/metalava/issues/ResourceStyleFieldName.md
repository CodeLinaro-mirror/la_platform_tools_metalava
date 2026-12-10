## Why This Happens

A resource field in `android.R.style` does not match the `FooBar_Baz` pattern
(`[A-Z][A-Za-z0-9]+(_[A-Z][A-Za-z0-9]+?)*`).

In Android XML, style names use dot-separated PascalCase hierarchy segments
(such as `Widget.Material.Button`), which AAPT converts to underscores in
`R.style` (`Widget_Material_Button`). Consistent PascalCase segments keep style
inheritance hierarchies clear and uniform.

## Example

```java
// Lowercase segments in android.R.style (from XML name "widget.custom_button").
public static final int widget_custom_button = 0x01030001;
```

```java
// PascalCase dot-separated XML style name ("Widget.CustomButton").
public static final int Widget_CustomButton = 0x01030001;
```

## How to Fix

- Name the XML style using dot-separated `PascalCase` segments (for example,
  `Widget.CustomButton`, producing `Widget_CustomButton` in `R.style`).

## Limitations

- Metalava only checks `android.R.style` and ignores library or app `R.style`
  classes.
- Because the regex requires at least one letter or digit after the initial
  uppercase letter in each segment (`[A-Z][A-Za-z0-9]+`), single-character
  segments (such as `Theme_A`) are rejected.
