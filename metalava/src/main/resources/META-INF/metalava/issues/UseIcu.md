## Why This Happens

An API return type, parameter, or field uses one of 11 legacy `java.util` or `java.text`
internationalization/formatting types instead of its richer `android.icu.*` counterpart:

- `java.util.Calendar`, `java.util.GregorianCalendar` -> `android.icu.util.*`
- `java.text.BreakIterator`, `Collator`, `DateFormat`, `DateFormatSymbols`,
  `DecimalFormat`, `DecimalFormatSymbols`, `MessageFormat`, `NumberFormat`,
  `SimpleDateFormat` -> `android.icu.text.*`

On Android API 24 and higher, the `android.icu.*` classes provide fuller Unicode and
CLDR localization support than the legacy `java.util` and `java.text` equivalents.

## Example

```java
// Uses legacy java.util.Calendar and java.text.NumberFormat.
@NonNull
public Calendar getStartTime() { ... }

public void setFormatter(@NonNull NumberFormat formatter) { ... }
```

```java
// Uses android.icu.* types on Android API 24+ (or java.time.* for date/time APIs).
@NonNull
public android.icu.util.Calendar getStartTime() { ... }

public void setFormatter(@NonNull android.icu.text.NumberFormat formatter) { ... }
```

## How to Fix

- For Android-specific APIs targeting API 24+, replace the legacy `java.util`/`java.text`
  type with the suggested `android.icu.*` type (or consider `java.time.*` types such as
  `Instant` or `ZonedDateTime` where date/time value types are more appropriate).
- For non-Android JVM or Kotlin Multiplatform libraries where `android.icu.*` does not
  exist, suppress or disable `UseIcu`.

## Limitations

- This rule is enforced by Metalava without a dedicated section in the published Android
  API guidelines.
- Metalava skips this check when an Android manifest sets `minSdkVersion < 24`, but keeps
  it enabled whenever `minSdkVersion` is unset—which can cause spurious warnings in pure
  JVM or Kotlin Multiplatform libraries that cannot depend on `android.icu.*`.
- Matching uses exact top-level type string comparison on legacy type-use sites (return
  types, parameters, fields), so generic type arguments and arrays (such as
  `List<Calendar>` or `DateFormat[]`) are not flagged.
