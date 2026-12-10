## Why This Happens

A public class or method name contains an all-uppercase acronym of two or more
consecutive capital letters (such as `URL`, `HTTP`, or `XML`) instead of
treating the acronym as a normal camelCase word (`Url`, `Http`, `Xml`).

Treating acronyms as regular words produces predictable, consistent identifiers
and avoids ambiguous boundaries between adjacent acronyms (such as `HTTPURL` vs.
`HttpUrl`).

## Example

```java
// All-caps acronyms in class and method names.
public final class HTTPClient {
    public void setXMLParser(@NonNull XMLParser parser) {}
}
```

```java
// Acronyms treated as regular words in camelCase/PascalCase.
public final class HttpClient {
    public void setXmlParser(@NonNull XmlParser parser) {}
}
```

## How to Fix

- Decapitalize all letters of the acronym except the first (for example, rename
  `getURL()` to `getUrl()` and `HTTPClient` to `HttpClient`).
- If a specific domain acronym (such as a standard unit or identifier) is
  intentionally capitalized across your project, allowlist it with
  `--api-lint-allowed-acronym` or suppress the warning where justified.

## Relationship to API Guidelines and Limitations

- Metalava checks both method names and class names, whereas the linked Android
  API Guideline section mentions only method names (though the Kotlin and Java
  style guides apply the same rule to class names as well).
- The acronym regex misses two-letter pluralized acronyms (such as `getIDs`,
  `getUIs`, or `getIOs`) and can suggest awkward casing for three-letter plurals
  (such as `APIs` or `getURLs`).
- Field, parameter, and package names are not checked. On classes, an
  `AcronymName` match short-circuits `EndsWithImpl` when both violations occur
  on the same class name.
- Legacy platform packages (`android.opengl.*`, `android.renderscript.*`,
  `android.database.sqlite.*`, `android.system.OsConstants`, and `android.R.*`)
  are exempt.
