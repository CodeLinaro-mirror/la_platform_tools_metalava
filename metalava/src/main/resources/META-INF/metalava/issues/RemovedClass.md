## Why This Happens

A class that was present in a previously released API surface is missing from
the current API. Removing a published class breaks both binary compatibility
(existing compiled callers throw `NoClassDefFoundError` at runtime) and source
compatibility (callers fail to compile).

## How to Fix

- Restore the class to the API surface.
- If the class should no longer be used for new code, keep it in the API,
  annotate it with `@Deprecated`, and document its replacement in a
  `@deprecated` Javadoc tag rather than removing it.
- For intentional removals that have been explicitly reviewed and approved,
  follow your project's removal policy and update the compatibility baseline
  only when approved.
