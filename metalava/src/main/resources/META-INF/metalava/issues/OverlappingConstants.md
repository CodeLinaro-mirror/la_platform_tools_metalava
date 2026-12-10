## Why This Happens

Two `int` constant fields containing `FLAG_` in the same prefix scope (the text
before `FLAG_`) have bit values whose bitwise AND is non-zero.

Bitmask flags are meant to be combined independently with bitwise OR (`|`).
Overlapping bit values make flags ambiguous or mutually conflicting when callers
combine or test them.

## Example

```java
// FLAG_C (0x3) overlaps with FLAG_B (0x2).
public static final int FLAG_A = 1 << 0; // 0x1
public static final int FLAG_B = 1 << 1; // 0x2
public static final int FLAG_C = 3;      // 0x3 (overlaps FLAG_A and FLAG_B)
```

```java
// Assign each flag a distinct power-of-two bit position.
public static final int FLAG_A = 1 << 0; // 0x1
public static final int FLAG_B = 1 << 1; // 0x2
public static final int FLAG_C = 1 << 2; // 0x4
```

## How to Fix

- Assign each bitmask flag a distinct power-of-two value (`1 << 0`, `1 << 1`,
  `1 << 2`, ...).
- If two distinct flag groups live in the same class, separate them with
  distinct prefixes before `FLAG_` (for example, `AUDIO_FLAG_*` and
  `VIDEO_FLAG_*`).
- If a constant is intentionally a shorthand combination of other flags (such as
  `FLAG_ALL`), verify that callers expect the mask and suppress
  `OverlappingConstants` on that constant.

## Limitations

- Metalava currently overwrites the previously seen value for each scope instead
  of accumulating the bitwise OR of all prior flags, so it only detects overlaps
  between consecutive `FLAG_*` fields in iteration order and misses non-adjacent
  overlaps (for example, `FLAG_A = 1`, `FLAG_B = 2`, `FLAG_C = 1` passes).
- Metalava checks only `int` constants and ignores `long` bitmask flags, even
  though the Android API Guidelines apply to both `int` and `long` flags.
- Value-to-name lookup in the diagnostic message is shared across prefix scopes,
  which can occasionally name a flag from another scope with the same numeric
  value.
