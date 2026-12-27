# Modernizing ExportXMLv2 for JDK 25

Status: **implemented** in 2.0.0 (2026-12). Sections 0–2 describe the state of
1.1.0 that motivated the change and are kept as the analysis; section 3 is what
was done; section 4 is the AOT assessment, re-measured after the change.
All numbers were measured on this machine (JDK 25.0.5.1, macOS arm64) with
1.1.0 before and 2.0.0 after. Commands are in [§5](#5-reproducing-the-measurements).

### What was done

| proposal | state in 2.0.0 |
|---|---|
| baseline Java 17 | `options.release = 17`, version 2.0.0, JUnit 6 |
| `msgpack-core` → own codec | `exml.io.msgpack` (`MsgPack`, `MsgPacker`, `MsgBufferPacker`, `MsgUnpacker`, `MsgType`), byte-identical output |
| Eclipse Collections → plain Java | `Span` is self-contained, `Alphabet` uses `HashMap`, `EnumConverter`/`MessagePackWriter` use `java.util` |
| guava, commons-lang3 → JDK | dropped (`String.join`, `Collections.reverse`, two helpers) |
| ASM/`ClassLoader` codegen → `MethodHandles` | `BeanAccessors` uses `MethodHandles.publicLookup()` on getter/setter/field; also caches schemas per class |
| `org.lz4:lz4-java` → `at.yawk.lz4:lz4-java` | 1.17.0 (CVE-2025-12183 fixed), `safeInstance()` + bounds-checked `LZ4SafeDecompressor` |
| writer/fixup/factory fixes | `xml:id` optional when writing, `_fixups` cleared, nil ids consumed on read, StAX factories cached per thread, no platform charsets |
| optional AOT task | `./gradlew aotCache` (JDK 25+) — measured counterproductive now, see §4 |
| tests | JUnit 4 → JUnit 6 (`useJUnitPlatform()`), 6 suites / 24 tests: new `TestMsgPack`, `TestSpan`, `TestBeanAccessors`, partial-`xml:id` round trip |
| remaining | `module-info.java` (only `Automatic-Module-Name` is set), deprecating `.exml.snp`, the Python `exmldoc` side |

Measured effect (small document, 17 words):

| | 1.1.0 | 2.0.0 |
|---|---|---|
| runtime dependencies (jars) | 15 | 4 |
| `Exml2Cqp` CLI, whole process | 0.165 s | **0.06 s** |
| `TuebaDocument.loadDocument` (in process) | 118 ms | **27 ms** |
| `TuebaTerminalSchema.<clinit>` | 105 ms | **6 ms** |
| warnings on JDK 25 (`--sun-misc-unsafe-memory-access=deny`) | crashes on msgpack and lz4 | none |

## 0. Summary (as of 1.1.0)

Nothing of ExportXMLv2 is *broken* on JDK 25 today: `./gradlew build` compiles
with `--release 8` and the 6 tests pass. What is JDK-8-bound is

1. the **build target** (`options.release = 8`, plus `-Xlint:-options` to hide
   the "source value 8 is obsolete" warning) — which caps the language level
   and the APIs the code may use, and
2. **four runtime dependencies** that sit at the end of their Java-8 line
   (Eclipse Collections 11, msgpack-core 0.9, snappy-java 1.1, lz4-java 1.8)
   plus one (ASM) that exists only for the runtime code generator — two of them
   use APIs the JDK is removing (`sun.misc.Unsafe` memory access, JNI) and one
   is EOL with a High CVE.

Three concrete problems on JDK 25/26:

| what | today on JDK 25 | on JDK 26 (defaults) |
|---|---|---|
| `org.msgpack:msgpack-core:0.9.15` | `sun.misc.Unsafe::arrayBaseOffset` warning | **crash**: `UnsupportedOperationException` at `MessageBuffer.<clinit>` |
| `org.lz4:lz4-java:1.8.0` (`LZ4Factory.unsafeInstance()`) | `sun.misc.Unsafe` + native-access warnings, **CVE-2025-12183 (High, OOB read)** | **crash** in `LZ4JavaUnsafeCompressor` |
| `org.xerial.snappy:snappy-java:1.1.10.13` | native-access warning (`System.load`) | broken unless native access is granted, else pure-Java fallback |

The proposal (§3, now implemented) was: keep the format and the schema-driven
model exactly as they are, raise the baseline to **Java 17**, drop 5 of the 7
runtime dependencies, replace the ASM/`ClassLoader` accessor generation with
`MethodHandles`, and publish that as 2.0 while 1.x keeps a Java 8 build (with
the CVE fixed, which the maintained lz4 fork still allows).

Java's AOT options (§4) are worth a small packaging step for the CLI, but they
are *not* the modernization path: they fix ~35 % of the CLI's wall clock, cannot
fix any dependency, cannot be shipped by a library, and the largest startup
cost (88 ms for the first Eclipse Collections class, 73 ms of schema
initialisation) survives an AOT cache untouched.

## 1. What is tied to JDK 8 today

### 1.1 The build

* `build.gradle:32-39` — `options.release = 8` and `options.compilerArgs << '-Xlint:-options'`.
* `README.md:16-24` — "compiled for Java 8 … runs unchanged on Java 8 and on
  every later release".
* `gradle-wrapper.properties` — Gradle 9.7.1, i.e. the *build* already needs
  Java 17+, only the *product* is held at 8.

JDK 25 `javac` still accepts `--release 8` (deprecated, warning suppressed by
`-Xlint:-options`); per JEP 182 that target will disappear in a future release
(`--release 6` went in 12, `7` in 20).

Consequence: no `record`, `sealed`, `switch` expressions, `var`, `String.isBlank`,
`List.of`, `Files.readString`, … The code is written in Java-5 style throughout
(`new IAccessor<>() { … }` anonymous classes, raw `Class`, `@SuppressWarnings("unchecked")`
casts). The built jar has 133 classes, **34 of them anonymous inner classes**
and 67 in `exml.tueba` alone.

### 1.2 Dependencies

| dependency | version | why it is pinned to Java 8 | status on JDK 25 (measured) | alternative |
|---|---|---|---|---|
| `org.eclipse.collections:eclipse-collections(-api)` | 11.1.0 | last Java 8 line (12.0.0 = Java 11, 13.0.0 = Java 17) | works, **but** the jar is *signed*: loading the first EC class costs **88 ms** of JAR signature verification (156 `sun/security/*` classes), and the AOT cache **skips** all of its classes ("Signed JAR") | **drop it** (6 call sites, see below) or move to 13.0.0 with the Java 17 baseline |
| `com.google.guava:guava` | 33.8.0-jre | Guava still targets Java 8 (not a blocker, see guava#6614) | fine | **drop it**: one call, `Lists.reverse(roots)` in `exml/tueba/util/SentenceTree.java:56` (3 MB of jar + 4 transitive jars for that) |
| `org.apache.commons:commons-lang3` | 3.22.0 | current release, Java 8+ | fine | **drop it**: `StringUtils.join` → `String.join`; `capitalize`/`uncapitalize` → 5-line helper (`BeanAccessors.java:69,175,191`, `DocumentWriter.java:231`, `WriteCoNLLX.java:52`, `SentenceTree.java:228`) |
| `org.ow2.asm:asm` | 9.11.1 | works on Java 8+, not the blocker — but it exists only for the runtime code generator | works | **drop it**, see §3.4 (`MethodHandles`); only needed if you keep generating bytecode, and then `MethodHandles.Lookup.defineHiddenClass` (Java 15+) replaces the `extends ClassLoader` trick |
| `org.msgpack:msgpack-core` | 0.9.15 | last line (0.9.x = Java 8, 0.9.10 dropped Java 7); upstream issues msgpack-java#917, #934 about Unsafe are open | **`sun.misc.Unsafe::arrayBaseOffset` warning**; `-Dsun.misc.unsafe…=deny` → `UnsupportedOperationException` in `MessageBuffer.<clinit>`; workaround `-Dmsgpack.universal-buffer=true` | **hand-written codec for the 12 msgpack primitives this code uses** (≈200 lines, wire format unchanged), or keep it with `-Dmsgpack.universal-buffer=true` as a stopgap |
| `org.xerial.snappy:snappy-java` | 1.1.10.13 | 1.1.7.6+ = Java 8, no newer line | **native-access warning** (`System.load`); with `--illegal-native-access=deny` it warns and falls back to a pure-Java codec (since 1.1.10.13); 1.1.10.12 and older have no fallback | keep + `-Dorg.xerial.snappy.purejava=true`, or drop `.exml.snp`; note the `.snp` framing is xerial's own `SnappyCodec` header, **not** the standard Snappy framing format, so the reader cannot be swapped for another library |
| `org.lz4:lz4-java` | 1.8.0 | unmaintained, last release 2019 | `UnsafeUtils` warning, native-access warning, and **CVE-2025-12183** (OOB read on untrusted input, CVSS 8.8, affects ≤ 1.8.0); `MessagePackWriter.java:270` calls `LZ4Factory.unsafeInstance()` which dies under `--sun-misc-unsafe-memory-access=deny` | **`at.yawk.lz4:lz4-java:1.17.0`** — drop-in fork, same `net.jpountz.*` packages, Java 7+, CVE fixed; use `LZ4Factory.safeInstance()` (verified: works with both `deny` flags, pure Java) or `nativeInstance()` + `--enable-native-access`. Note `LZ4BlockOutputStream` is not the LZ4 *frame* format, so aircompressor/zstd cannot replace it without changing the `.exml.lz4` files |
| `com.fasterxml:aalto-xml` + `org.codehaus.woodstox:stax2-api` | 1.4.0 / 4.3.2 | aalto 1.4.0 raised its baseline from Java 6 to 8 — it is the one dependency that is *modern*, ships a `module-info.class`, and is not a problem | fine | keep (the JDK's built-in StAX is the zero-dependency fallback, but slower) |
| `junit:junit` | 4.13.2 | test only | fine | JUnit 6 (Java 17) or 5.14 (Java 8) with the baseline bump |

### 1.3 Functionality that is JDK 8 shaped

* **Runtime bytecode generation in `exml.objects.BeanAccessors`**
  (`BeanAccessors.java:37`): `extends ClassLoader`, `V1_7` class files, class
  names in the *default package* (`Auto_<Class>_<attr>`, `BeanAccessors.java:126`),
  `findLoadedClass` + `defineClass`. Works on 25, but it is the piece that
  blocks a clean JPMS module (a bean class in a named module needs
  `--add-opens` for the field/constructor lookups), blocks a closed-world AOT
  build, and forces a custom `ClassLoader` into a library that otherwise needs none.
* **Schema initialisation as static initialisers**: `TuebaTerminalSchema.instance`
  builds 11 attributes + 4 relations from 30+ anonymous `IAccessor` classes.
  First touch costs ~105 ms, of which ~73 ms is what remains even with an AOT cache.
* **`Span extends IntArrayList`** (`Span.java:5`) — a third-party class is part
  of the public API, so the Eclipse Collections dependency cannot simply be
  bumped or dropped without a binary-incompatible change.
* **StAX provider lookup per document**: `XMLInputFactory.newInstance()` in
  `DocumentReader.java:302` and `Exml2Cqp.java:150`, `XMLOutputFactory.newInstance()`
  in `DocumentWriter.java:246`. Measured: 8.3 ms the first time, 0.2 ms after.
* **No module descriptor**, and the leftover package `elkfed.ml.util` (`Alphabet`)
  is in the public API (`ObjectSchema.slotnames`).
* **Writer requires `xml:id`**: `DocumentWriter.java:120` writes
  `tn.getXMLId()` unconditionally; the sample file has no ids and
  `TestRoundTrip` works around it by assigning `w0..wN`. The CLI
  (`MessagePackReader.main`) crashes with an NPE on such a file.
* **`_fixups` is never cleared** (`MessagePackReader.java:191`,
  `DocumentReader.java:222`): the fix-up list grows and is re-applied on every chunk.

## 2. Compatibility with JDK 25: what the tests and the JVM say

```
$ ./gradlew --offline build          # OK, 6 tests, 3 suites
$ java -cp … exml.io.MessagePackWriter simple.exml.xml out.exml.lz4
WARNING: sun.misc.Unsafe::arrayBaseOffset has been called by net.jpountz.util.UnsafeUtils
WARNING: java.lang.System::loadLibrary has been called by net.jpountz.util.Native
$ java -cp … exml.io.MessagePackWriter simple.exml.xml out.exml.snp
WARNING: java.lang.System::load has been called by org.xerial.snappy.SnappyLoader
WARNING: sun.misc.Unsafe::arrayBaseOffset has been called by org.msgpack.core.buffer.MessageBuffer
$ java --sun-misc-unsafe-memory-access=deny … out.exml.bin       # plain msgpack
java.lang.UnsupportedOperationException: arrayBaseOffset at org.msgpack.core.buffer.MessageBuffer.<clinit>
$ java --sun-misc-unsafe-memory-access=deny … out.exml.lz4
java.lang.ExceptionInInitializerError at net.jpountz.lz4.LZ4Factory.unsafeInstance
$ java --sun-misc-unsafe-memory-access=deny -Dmsgpack.universal-buffer=true …   # OK
$ java --illegal-native-access=deny … out.exml.snp                              # OK, warns, pure Java
$ java --sun-misc-unsafe-memory-access=deny --illegal-native-access=deny … Lz4Safe   # LZ4Factory.safeInstance: OK
```

JDK 26 turns the Unsafe phase from *warn* to *throw* (JEP 498), removal follows
in JDK 28+. So the msgpack and lz4 paths have a deadline, the snappy path has a
flag requirement — that is the whole of the "not compatible with JDK 25/26" list.

## 3. Proposal

### 3.1 What must not change (the spirit of the library)

1. **The EXML file format.** Schema section + body, `xml:id` references, spans
   as word-id pairs with holes, inline serialisation, one file that is
   diff-able and can be edited with cut and paste in a text editor. This is the
   product; the Java library is one of two readers (the Python `exmldoc` is the
   other). The XML and the msgpack wire format stay **byte-compatible**, so
   existing corpora and the Python sibling keep working. Golden-file tests
   (XML and `.exml.bin`) should guard that.
2. **Ad-hoc annotation levels.** `markableLevelByName(name, true)` creating a
   level on the fly and `GenericMarkable` accepting attributes that no schema
   declared is the feature computational linguistics users come for.
3. **Schema-driven, index-based storage.** `Alphabet` slot indices +
   `Object[] _slots` in `GenericObject` is what makes it fast and what makes
   ad-hoc attributes cheap. Keep it; modernise the plumbing around it.
4. **A columnar binary companion** with optional compression, for the
   production-size case (`.exml.bin[.gz]`).
5. **Zero configuration for consumers.** No JVM flags should be needed to use
   the library (today you need `-Dmsgpack.universal-buffer=true` and
   `--enable-native-access` to get warning-free output).

### 3.2 New baseline: Java 17

`options.release = 17`, built and CI-tested with JDK 25 (and 17), because

* JUnit 6 and Eclipse Collections 13 are already at 17 — the whole tooling
  ecosystem has moved there,
* 17 is the oldest LTS still getting updates, and the code gets `record`,
  `sealed`, `switch` expressions, text blocks, pattern matching and `instanceof`
  patterns without jumping to a newer baseline,
* JDK 21/25 features (`List.reversed()`, pattern matching for `switch`,
  sequenced collections, virtual threads to read documents in parallel) stay
  *optional*; the library compiles and runs on 17.

Keep the 1.x line published with `options.release = 8` for users who cannot
move, but **fix the lz4 CVE there**: `at.yawk.lz4:lz4-java` is Java 7+, so
1.1.1 can be released today without raising the baseline. Publish the
modernised line as `2.0.0` (group `de.versley`, artifact `exportxml` unchanged).

### 3.3 Dependency plan

Target: **two** runtime dependencies (`aalto-xml` + `stax2-api`) instead of seven,
no `sun.misc.Unsafe`, no JNI by default, no signed jars.

| today | after | note |
|---|---|---|
| `org.lz4:lz4-java:1.8.0` | `at.yawk.lz4:lz4-java:1.17.0`, `LZ4Factory.safeInstance()` | drop-in, CVE fixed, `.exml.lz4` files unchanged. `nativeInstance()` only if the user enables native access |
| `org.xerial.snappy:snappy-java` | drop the dependency, or keep with `-Dorg.xerial.snappy.purejava=true` | `.snp` uses xerial's own `SnappyCodec` header; if `.snp` goes away, keep a read-only path in 2.0 that converts old files to `.exml.bin.gz` |
| `org.msgpack:msgpack-core` | own codec in `exml.io` | the code uses `packArrayHeader/packMapHeader/packString/packInt/packNil/addPayload` and `unpack*`/`getNextFormat` only; msgpack's wire format is 20 lines of spec, so a `DataOutputStream`-based codec keeps `.exml.bin` byte-identical and removes the last Unsafe user. (Stopgap for 1.x: `-Dmsgpack.universal-buffer=true` in the start scripts) |
| `org.eclipse.collections:*` | drop | `IntArrayList` in `Span`/`SpanAccessor`/`MessagePackWriter` → `int[]` + `size`; `ObjectIntHashMap` in `Alphabet` → `HashMap<T,Integer>` (or a 40-line open-addressing IntMap); `IntObjectMap`/`ObjectIntMap` in `EnumConverter` → `ArrayList` + `HashMap`. Removes 88 ms of signed-jar verification per JVM start and makes the AOT cache smaller |
| `com.google.guava` | drop | `Lists.reverse` → `Collections.reverse` on a copy |
| `org.apache.commons:commons-lang3` | drop | `String.join`, `Character.toUpperCase` |
| `org.ow2.asm` | drop | see §3.4 |
| `aalto-xml`, `stax2-api` | keep | already Java 8+, has `module-info.class` |
| `junit:junit:4` | `org.junit.jupiter:*` 6.x | Java 17 baseline; `@Rule TemporaryFolder` → `@TempDir` |

Compression story after this: `.exml.xml` (text, default), `.exml.bin` (own
codec, no deps), `.exml.bin.gz` (`java.util.zip`, 100 % JDK), `.exml.lz4`
(optional, pure Java), `.exml.snp` deprecated. If a modern codec is wanted
later, `io.airlift:aircompressor` 3.x (pure Java + FFM, Java 22+) is the
maintained option, but it is a *new* stream format, i.e. a second
format-generation question, not a drop-in.

### 3.4 Code changes that carry the modernization

**a) No runtime bytecode generation.** `IAccessor` stays the abstraction; the
bytecode is replaced by a `MethodHandle`:

```java
MethodHandle getter = MethodHandles.lookup().unreflect(getMethod).asType(
        methodType(Object.class, Object.class));
return new IAccessor<>() {
    public V get(E o) { try { return (V) getter.invokeExact(o); } catch (Throwable t) { throw new RuntimeException(t); } }
    public void put(E o, V v) { … setter … }
};
```

That deletes `ClassWriter`/`Opcodes`, `extends ClassLoader`, `findLoadedClass`
and the default-package `Auto_*` classes (one per bean property, defined at run
time); it makes beans
in named modules work without `--add-opens` (public members only), and it makes
the library usable in a closed-world (native-image) build. Keep the annotation
discovery (`@EXMLAttribute`, `@EXMLRelation`, `@MarkableSchema`) — that is the
part users actually rely on. If raw `MethodHandle` invocation ever shows up in a
profile, `LambdaMetafactory` (Java 8) is the next step, and only after that
`Lookup.defineHiddenClass` (Java 15+) with ASM.

**b) Schema objects become records, accessors become lambdas.**
`record Attribute<T,V>(String name, IAccessor<T,V> accessor, IConverter<V> converter)`,
`record Relation<T,M>(String name, …)`, and in `exml.tueba` replace the
anonymous `new IAccessor<TuebaTerminal,String>() { … }` blocks by static factory
methods (`IAccessor.of(TuebaTerminal::getWord, TuebaTerminal::setWord)`). Same
API, a third of the classes to load and initialise, no `String.format` on the
hot paths.

**c) `Span` stops extending a third-party class.** Keep the methods
(`getStart`, `getEnd`, `getHoles`, `spanLength`, `setOrUnion`) — that is the
API that is documented and used; back it with an `int[]` and `size`, implement
`Iterable<Integer>`. This is the one intentional binary-incompatible change,
hence 2.0.

**d) Small things that JDK 25 makes easy and that fix real bugs.**
* cache one `XMLInputFactory`/`XMLOutputFactory` per thread (8 ms per document today);
* `DocumentWriter` must not NPE on a missing `xml:id`: either omit the attribute
  or synthesise `word_1..n` (the tests already work around this; the CLI crashes);
* clear `_fixups` after applying them (they are re-applied per chunk today);
* `StandardCharsets.UTF_8` everywhere instead of platform defaults;
* `module-info.java` (`de.versley.exml`, `requires java.xml`) and
  `Automatic-Module-Name` in the manifest; `elkfed.ml.util` stays as a deprecated
  alias so no import breaks, `exml.tueba`/`exml.simple` stay as they are.

### 3.5 Sequence

| step | content | risk |
|---|---|---|
| 0 (1.1.1, Java 8) | lz4 → `at.yawk.lz4`, `safeInstance()`; `-Dmsgpack.universal-buffer=true` in the start scripts; document `--enable-native-access` | none, fixes a High CVE |
| 1 (2.0.0, Java 17) | `options.release = 17`; drop guava/commons-lang3/EC/ASM; MethodHandles; records/lambdas; `Span`; writer/fixups/factory fixes; JUnit 6 | API binary break only in `Span` and the generated accessor class names |
| 2 | own msgpack codec; `module-info`; golden-file tests for both wire formats; optional `.exml.bin.zst` | format work, needs the exmldoc side |
| 3 | packaging: AOT cache task for the CLI (§4), `jlink`/`jpackage` if a standalone tool is wanted | per-platform artifact |

Each step is releasable on its own, and step 0 can ship immediately.

## 4. Do the recent AOT options help?

What JDK 25 offers:

* **JEP 483** — AOT class loading & linking, two steps (`-XX:AOTMode=record` /
  `-XX:AOTMode=create -XX:AOTConfiguration=…`), plus `-XX:+AOTClassLinking`.
* **JEP 514** — the ergonomic one-step form: `-XX:AOTCacheOutput=app.aot` to
  train, `-XX:AOTCache=app.aot` to use.
* **JEP 515** — AOT method profiles (training run records profiles, loads
  earlier).
* This is *class* AOT (Leyden), not `javac` AOT and not GraalVM native-image.

Measurements (`simple.exml.xml`, 17 words) — 1.1.0, the version this section
was written for:

| scenario | no AOT | with AOT cache |
|---|---|---|
| `Exml2Cqp` CLI, whole process | 0.165 s | **0.105 s** |
| `TuebaDocument.loadDocument`, whole process | 0.16 s | **0.10 s** |
| in-process load time | 118 ms | **67 ms** |
| `TuebaTerminalSchema.<clinit>` | 105 ms | **75 ms** |
| `TuebaNodeSchema.<clinit>` / `new TuebaDocument()` | 0.5 / 2.8 ms | 0.0 / 0.2 ms |
| `XMLInputFactory.newInstance()` (first) | 8.3 ms | 3.5 ms |
| cache size | – | 18.5 MB (for 15 MB of jars) |

### Re-measured after the change (2.0.0)

| scenario | no AOT | with AOT cache |
|---|---|---|
| `Exml2Cqp` CLI, whole process | **0.06 s** | 0.08 s |
| in-process load time | **27 ms** | – |
| `TuebaTerminalSchema.<clinit>` | **6 ms** | – |
| `XMLInputFactory.newInstance()` (first) | 11 ms (once per thread, cached afterwards) | – |
| cache size | – | 12.7 MB |

The cache *is* mapped (`Opened AOT cache`) and still costs more than it saves:
with the signed Eclipse Collections jar and the generated accessor classes
gone, the CLI starts in 60 ms and the 12.7 MB archive (mmap + relocation)
adds 20 ms. That is the confirmation of the prediction above: AOT was a
workaround for the dependency weight, not a fix. `./gradlew aotCache` stays in
the build, opt-in, for the case where a distribution wants it.

What it helps with: **JVM startup and class loading**, i.e. ~35–40 % of wall
clock for small documents and short CLI runs. It also archived the classes that
`BeanAccessors` defines at runtime — the log shows
`Auto_MyMarkable_label … source: shared objects file`, so the AOT cache does
cover dynamically defined classes in JDK 25.

What it does not help with:

* **Throughput.** The training run records class metadata (and, with JEP 515,
  profiles), not optimised code. Parsing a corpus is dominated by StAX events,
  `HashMap`/`String` work and I/O. Zero effect.
* **The dependency problems of §2.** AOT is a VM feature; it cannot make
  `msgpack-core` stop calling `Unsafe`.
* **The largest remaining startup cost.** 73 ms of `TuebaTerminalSchema` static
  init survive the cache, and they are mostly (a) 30+ anonymous accessor classes
  to initialise and (b) **JAR signature verification of the signed Eclipse
  Collections jar** (156 `sun/security/*` class inits). The cache even refuses
  to archive those classes: `Skipping org/eclipse/collections/…: Signed JAR`.
  Dropping Eclipse Collections and the generated classes is worth ~85 ms and
  needs no AOT at all — and it is what makes the AOT cache *work better*.
* **Library consumers.** A cache is built from *one* application's exact
  classpath and JVM build. Changing nothing but the size of the driver jar made
  JDK 25 reject the cache (`shared class paths mismatch`) and silently fall back
  to a normal run. So ExportXMLv2 cannot ship an AOT cache; its users' own
  caches will pick up the library's classes for free once they use
  `-XX:AOTCacheOutput` in their own pipeline. Shipping an 18 MB, JVM-version-,
  platform- and classpath-specific file per release is not something a library
  should do.
* **Native-image** (the other AOT option): a closed-world build would need the
  reflexive bean discovery to be replaced or described by reachability metadata,
  and runtime class generation (§3.4a) simply does not exist there. Feasible
  after step 1, and only interesting for a standalone `exml` CLI, not for the
  library. Not a first step.

**Recommendation on AOT** (as implemented): treat it as packaging, not as
modernization.

1. Do §3.3/§3.4 first — that is where the startup and the compatibility come from.
2. Add one optional Gradle task for the distribution (`aotCache`,
   `-XX:AOTCacheOutput=build/aot/exml2cqp.aot`, JDK 25+, per platform) and
   mention `-XX:AOTCache=` in the README. Expect ~35 % less wall clock for small
   CLI runs; do not expect anything for bulk conversion.
3. Re-measure after step 1: with EC, ASM and the anonymous accessor classes
   gone, the remaining start-up is small enough that the per-platform 18 MB
   artifact is probably not worth shipping. A `jlink`/`jpackage` runtime image
   (also a JDK 25 option) is the more useful lever if the CLI is meant to be
   handed to non-Java users.

## 5. Reproducing the measurements

The golden-file check that guards the wire formats compares the output of the
old and the new jar byte for byte (`.exml.bin`, `.exml.bin.gz`, `.exml.lz4`,
the XML dump and the binary→XML round trip are identical; `.exml.snp` is
identical only while the native snappy codec is used, because the pure-Java
fallback compresses slightly differently).

### 2.0.0 (after)

```bash
CP="build/libs/ExportXMLv2-2.0.0.jar:$(ls lib/*.jar | tr '\n' ':')"

./gradlew clean build            # 24 tests, 6 suites; lib/ gets the 4 runtime jars
./gradlew aotCache               # JDK 25+: build/aot/exml2cqp.aot (12.7 MB), optional

# nothing needs Unsafe or native access any more:
java --sun-misc-unsafe-memory-access=deny --illegal-native-access=deny \
     -cp "$CP" exml.io.MessagePackWriter test/exml/io/simple.exml.xml /tmp/out.exml.bin      # silent
java --sun-misc-unsafe-memory-access=deny --illegal-native-access=deny \
     -cp "$CP" exml.io.MessagePackWriter test/exml/io/simple.exml.xml /tmp/out.exml.lz4      # silent
java --sun-misc-unsafe-memory-access=deny --illegal-native-access=deny \
     -cp "$CP" exml.io.MessagePackWriter test/exml/io/simple.exml.xml /tmp/out.exml.snp      # warns, pure-Java fallback

time java -cp "$CP" exml.util.Exml2Cqp test/exml/io/simple.exml.xml >/dev/null               # 0.06 s
time java -XX:AOTCache=build/aot/exml2cqp.aot -cp "$CP" exml.util.Exml2Cqp … >/dev/null      # 0.08 s (slower)
```

### 1.1.0 (before)

```bash
CP="build/libs/ExportXMLv2-1.1.0.jar:$(ls lib/*.jar | tr '\n' ':')"

# 1. baseline build and tests on JDK 25
./gradlew --offline build

# 2. the warnings / the hard failures
java -cp "$CP" exml.io.MessagePackWriter test/exml/io/simple.exml.xml /tmp/out.exml.snp
java -cp "$CP" exml.io.MessagePackWriter test/exml/io/simple.exml.xml /tmp/out.exml.lz4
java --sun-misc-unsafe-memory-access=deny -cp "$CP" exml.io.MessagePackWriter test/exml/io/simple.exml.xml /tmp/out.bin
java --sun-misc-unsafe-memory-access=deny -Dmsgpack.universal-buffer=true -cp "$CP" exml.io.MessagePackWriter test/exml/io/simple.exml.xml /tmp/out.bin
java --illegal-native-access=deny --sun-misc-unsafe-memory-access=allow -Dmsgpack.universal-buffer=true -cp "$CP" exml.io.MessagePackWriter test/exml/io/simple.exml.xml /tmp/out.exml.snp

# 3. the signed Eclipse Collections jar
java -Xlog:class+init=info -cp lib/eclipse-collections-11.1.0.jar:… TimeEC   # 88 ms, 156 sun/security inits
for j in lib/*.jar; do echo -n "$j "; unzip -l "$j" | grep -cE "META-INF/.*\.(SF|RSA)$"; done

# 4. AOT cache (JEP 483/514)
java -XX:AOTMode=record  -XX:AOTConfiguration=app.aotconf -cp "$CP" exml.util.Exml2Cqp test/exml/io/simple.exml.xml >/dev/null
java -XX:AOTMode=create  -XX:AOTConfiguration=app.aotconf -XX:AOTCache=app.aot -cp "$CP"
time java -cp "$CP"                         exml.util.Exml2Cqp test/exml/io/simple.exml.xml >/dev/null   # 0.165 s
time java -XX:AOTCache=app.aot -cp "$CP"    exml.util.Exml2Cqp test/exml/io/simple.exml.xml >/dev/null   # 0.105 s
# one-step form (JEP 514): -XX:AOTCacheOutput=app.aot instead of record/create
# invalidating the cache: rebuild any jar on the classpath
java -XX:AOTCache=app.aot -Xlog:aot=info -cp "$CP" …   # "shared class paths mismatch"
```
