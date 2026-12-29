## Why This Happens

A method return type, parameter, or field exposes a concrete collection implementation
(such as `ArrayList`, `HashMap`, `HashSet`, or `android.util.ArrayMap`) instead of a
general collection interface (`List`, `Set`, `Map`, or `Collection`).

Exposing a concrete implementation locks the API into a specific internal data structure
and prevents switching to a more efficient or specialized implementation later without
breaking binary and source compatibility.

## Example

```java
// Exposes concrete ArrayList and HashMap implementations in the API signature.
@NonNull
public ArrayList<String> getTags() { ... }

public void setMetadata(@NonNull HashMap<String, String> metadata) { ... }
```

```java
// Exposes collection interfaces so implementations can evolve freely.
@NonNull
public List<String> getTags() { ... }

public void setMetadata(@NonNull Map<String, String> metadata) { ... }
```

## How to Fix

- Replace concrete list types (`ArrayList`, `LinkedList`, `Vector`, `Stack`) with `List`
  or `Collection`.
- Replace concrete set types (`HashSet`, `android.util.ArraySet`) with `Set`.
- Replace concrete map types (`HashMap`, `android.util.ArrayMap`) with `Map`.

## Limitations

- Metalava checks a fixed list of eight concrete collection classes: `java.util.Vector`,
  `java.util.LinkedList`, `java.util.ArrayList`, `java.util.Stack`, `java.util.HashMap`,
  `java.util.HashSet`, `android.util.ArraySet`, and `android.util.ArrayMap` (with a
  legacy exemption for `ArrayList` on `android.os.Bundle`).
- Other concrete collection types such as `TreeMap`, `TreeSet`, `LinkedHashMap`,
  `LinkedHashSet`, `ArrayDeque`, `ConcurrentHashMap`, `androidx.collection.ArrayMap`,
  and `androidx.collection.ArraySet` are not flagged.
- The check runs on return types, parameters, and fields (including nested generic type
  arguments), but does not run on record components, type parameter bounds, or
  supertypes.
