---
name: signature-reader-concurrency
description: >-
  Enforces thread-safety, Java Memory Model (JMM), and memory-leak prevention
  invariants for Metalava's signature-reading runtime closure
  (`metalava-api-model`, `metalava-model-text`, `metalava-model`, and
  `metalava-reporter`). Use whenever modifying `SignatureReader`,
  `SignatureReaderProvider`, `SignatureStreamProvider`, `ApiFile`,
  `SingleSignatureFileParser`, `KWaySignatureIterator`, `FileFormat`,
  `ErasedTypeScope`, `DefaultModifierList`, `TypeItem`, `ValueFactory`,
  `ValueProvider`, `ValueParser`, `Token`, `Codebase.Config`,
  `AnnotationManager`, or any shared cache, singleton, or lazy property
  reachable during signature parsing or streaming.
---

# Signature Reading Thread Safety and Memory Hygiene

Metalava's signature-reading runtime closure (`metalava-api-model`,
`metalava-model-text`, `metalava-model`, and `metalava-reporter`) is embedded in
long-lived, multi-threaded JVM servers that parse and stream API signature files
concurrently across requests. Changes in these modules must preserve thread
safety, prevent cross-request heap retention, and keep concurrency regression
tests effective.

## 1. Concurrency Threat Model

Every change in the signature-reading closure must preserve all four regimes:

1. **Concurrent independent parses and streams (must be thread-safe)**: Multiple
   threads concurrently calling `SignatureReader.parse*`,
   `SignatureReader.streamClasses`, `SignatureReader.streamEnrichedDelta`, or
   `ApiFile.parseApi*` on independent inputs must never race, corrupt shared
   state, throw spurious `NullPointerException` /
   `UninitializedPropertyAccessException`, or deadlock.
2. **Long-lived server JVM lifecycle (must be leak-free and bounded)**: Repeated
   parses over days or weeks in a single JVM must never retain `Codebase` graphs
   in static caches, grow global caches unboundedly from untrusted input
   identifiers, or overflow global 32-bit counters.
3. **Single-threaded stream with parallel worker pool (must be safe across
   distinct `ApiClass`es)**: Consuming `Stream<ApiClass>` sequentially on one
   thread and handing each *distinct* `ApiClass` to separate worker threads
   (after safe publication) must be safe even when yielded classes share
   enclosing state (such as `ErasedTypeScope` or `ParsedPackageStub`).
4. **Single-instance thread confinement**: Individual `ApiCodebase`, `ApiClass`,
   and `Stream<ApiClass>` instances remain thread-confined (not safe for
   concurrent multi-threaded reads on the same instance) and require safe
   publication across thread handoffs. Keep public KDoc on `metalava-api-model`
   accurate if contracts change.

## 2. Thread-Safety and JMM Rules

- **No unsynchronized mutable static, companion, or singleton state**: Never
  store unsynchronized `MutableMap`, `HashMap`, `LinkedHashMap`, `MutableList`,
  or plain `Array` instances in `object`, `companion object`, top-level
  properties, or global singletons (e.g., `DefaultModifierList.cache`,
  `TokenType.registry`, `JavaLangPackage.DEFAULT`). Use `ConcurrentHashMap`,
  `AtomicReferenceArray`, or immutable data structures.
- **Never use `LazyThreadSafetyMode.NONE` on globally reachable objects**:
  `UnsafeLazyImpl` can throw `NullPointerException` (`initializer!!()`) and
  unsafely publish non-`final` fields under concurrent cold start (e.g.,
  `TypeStringConfiguration.isDefault`,
  `ValueFactory.specialFieldsToReplacementValue`,
  `FileFormat.NamedStyle.propertyMap`, `DefaultTypeItemParser.valueParser`
  inside `ValueParser.DEFAULT`). Use default synchronized `lazy`, or
  `LazyThreadSafetyMode.PUBLICATION` only for pure, idempotent immutable values.
- **Never use `lateinit var` for lazy caches on shared or cross-class objects**:
  `kotlinc` compiles `if (!::x.isInitialized)` followed by `return x` into two
  separate plain reads, allowing JMM reordering to throw
  `UninitializedPropertyAccessException` (e.g.,
  `DefaultTypeItem.cachedDefaultType`/`cachedErasedType`,
  `BaseCachingValueProvider._value`). Use `@Volatile` nullable fields captured
  into a local `val` before null-checking, and guard the cache-miss path with
  `synchronized(this)` double-checked locking whenever initialization is
  non-idempotent or calls non-thread-safe code (such as
  `BaseCachingValueProvider.provideValue()`).
- **Never publish transient sentinels into shared caches**: In state shared
  across distinct streamed classes (such as `ErasedTypeScope.PopulatedScope`),
  never write temporary cycle-breaking placeholders (e.g., `Ljava/lang/Object;`)
  into a shared cache array where sibling worker threads can observe and
  permanently cache the wrong result. Track cycle detection on the call stack
  and publish only final resolved values.
- **Keep `<clinit>` initialization strictly acyclic**: Never allow class
  `A.<clinit>` to depend on `B` while `B.<clinit>` constructs or references `A`
  (e.g., `FileFormat` <-> `FileFormat.Version`), which causes permanent JVM
  class-initialization deadlocks under concurrent cold start.
- **Avoid process-global monotonic counters and subtraction comparators**: Scope
  per-codebase rank counters onto `DefaultCodebase` instead of a global
  `AtomicInteger` (preventing cross-core contention and 32-bit signed wraparound
  in long-lived servers), and compare integer ranks with `compareTo` rather than
  `o1.sortingRank - o2.sortingRank`.
- **Allocate per-parse collaborators fresh per parse**: Never share
  `Codebase.Config`, `AnnotationManager` (`NoOpAnnotationManager` /
  `BaseAnnotationManager`), `Reporter`, `TypeItemParser`, or `TextTypeParser`
  across independent parses (`Codebase.Config.NOOP` must return a fresh
  `Config()`, and `TextSignatureReaderProvider` must create a fresh config per
  parse).

## 3. Memory-Leak Prevention Rules

- **Zero `Codebase`-specific data in static or singleton caches**: Global caches
  must **never** retain `Codebase`, `Item`, `AnnotationItem`, `AnnotationInfo`,
  `AnnotationContext`, `ClassResolver`, `Reporter`, codebase-bound `TypeItem`s,
  or lambdas/closures capturing them.
  - Only pure value objects with no `Codebase` back-references may be cached
    globally (for example, `DefaultModifierList.cache` caches entries *only*
    when `annotations.isEmpty()`).
  - Never cache `NoOpAnnotationManager` or `BaseAnnotationManager` across
    parses: `NoOpAnnotationInfo` retains `AnnotationItem -> annotationContext`
    (the entire `DefaultCodebase`).
- **Bound static caches keyed by input-derived identifiers**: Never cache
  negative lookups or arbitrary parsed identifiers without an upper bound in a
  process-wide map (for example, `JavaLangPackage.DEFAULT` caps negative entries
  via `maxNegativeCacheSize`). Any static cache keyed by input text must either
  enforce a hard size cap or be scoped to a single parse/codebase.
- **Avoid `ThreadLocal` retention across pooled threads**: Do not store
  `Codebase`, parser state, or large buffers in `ThreadLocal`s; if a
  `ThreadLocal` is unavoidable, clear it unconditionally in a `finally` block.
- **Preserve GC collectability**: Any change touching static caches,
  `Codebase.Config`, `AnnotationManager`, or `SignatureReader` providers must
  keep parsed `ApiCodebase` instances eligible for garbage collection once the
  caller drops its reference (verified by `SignatureReaderConcurrencyTest`).

## 4. Writing Effective Concurrency and GC Tests

Avoid concurrency tests that pass vacuously due to warm JVM caches or unintended
happens-before edges:

- **Cross map resize thresholds and check cross-thread identity**: When testing
  concurrent map population (e.g., `ModifierListTest`), generate at least 64
  distinct uncommon keys (crossing multiple resize thresholds even if common
  keys are pre-warmed) and assert cross-thread `assertSame` via a shared
  `ConcurrentHashMap`.
- **Stress cold caches every iteration**: Mirror `TypeItemTest` /
  `TypeStringConfigurationTest` by creating fresh instances inside a `repeat`
  loop behind a per-iteration `CyclicBarrier`.
- **Test cold `<clinit>` and global `lazy` races in isolation**: Load tightly
  coupled classes together (e.g., `FileFormat*`, `CustomizableProperty*`, and
  `*PropertyMap*`) inside a parallel-capable (`registerAsParallelCapable()`)
  child-first `URLClassLoader` per iteration, racing threads behind a
  `CyclicBarrier`, and close each loader with `.use { ... }`.
- **Do not mask JMM visibility with `ExecutorService.submit`**: Submitting work
  after constructing an object on the main thread establishes a happens-before
  edge. Start producer and consumer threads behind a `CyclicBarrier` and publish
  IDs/handles with `VarHandle` opaque access (as in `TokenTest`) when testing
  lock-free publication.
- **Gate worker-pool streaming tasks**: When testing parallel processing of
  streamed `ApiClass` instances (as in `SignatureReaderConcurrencyTest`), hold
  workers on a `CountDownLatch(1)` released in `finally` after `stream.forEach`
  completes so workers genuinely race on cold shared package and scope state.
- **Verify GC directly**: In `WeakReference` GC tests, assert
  `assertEquals(0, retainedCount, ...)` directly after the retry loop rather
  than relying on a stale boolean flag.

## 5. Verification

Run targeted concurrency tests with `--rerun` (multiple fresh-JVM iterations
when modifying synchronization or caches) along with formatting checks:

```bash
./gradlew \
  :metalava-model:test --rerun \
    --tests "com.android.tools.metalava.model.ModifierListTest" \
    --tests "com.android.tools.metalava.model.CodebaseConfigTest" \
    --tests "com.android.tools.metalava.model.TypeItemTest" \
    --tests "*TypeStringConfigurationTest" \
    --tests "com.android.tools.metalava.model.value.ValueFactoryTest" \
    --tests "com.android.tools.metalava.model.type.JavaLangPackageTest" \
    --tests "com.android.tools.metalava.model.item.DefaultItemSortingRankTest" \
    --tests "com.android.tools.metalava.model.parser.TokenTest" \
    --tests "*BaseCachingValueProviderTest" \
  :metalava-model-text:test --rerun \
    --tests "com.android.tools.metalava.model.text.FileFormatTest" \
    --tests "*TextSignatureReaderProviderTest" \
    --tests "*ErasedTypeDescriptorResolverTest" \
    --tests "*SignatureReaderConcurrencyTest" \
  :metalava-api-model:check \
  :metalava-model:ktCheck :metalava-model-text:ktCheck
```
