# 01 — DEX Injection & IME Hooks

## 1. Studio DEX Build Pipeline (`dex/build_studio.py`)

[build_studio.py](../../dex/build_studio.py) compiles all Studio code into a single DEX file (`dex/studio.dex`, bundled as `classes5.dex`):

1. **Locate toolchain**: `android-36/android.jar`, `build-tools/35.0.0/d8`, and Termux's `apktool.jar`.
2. **Compile `SmaliAsm.java`** (if `SmaliAsm.class` is missing) against `apktool.jar`.
3. **Compile `dex/stubs/**/*.java`** (Java 8 target) — compile-time-only stubs for obfuscated Gboard classes and `CustomStudio*` subclasses. These stubs are **never** packaged into `studio.dex`.
4. **Compile `dex/studio_src/**/*.java`** (Java 8 target) against `android.jar` and the stub classpath.
5. **Pack Studio classes only** into `studio_classes.jar` (`ZIP_STORED`).
6. **Assemble `dex/studio_smali/**/*.smali`** via `SmaliAsm 21` into `studio_smali.dex`.
7. **Merge via `d8 --min-api 29 --lib android.jar`** to produce a single `classes.dex`, asserting no overflow into `classes2.dex`, and copy to `dex/studio.dex` (602,868 bytes).

### Compile-Time Stub Contract Verification (`P04` Fix)
In `dex/stubs/com/custom/gboard/CustomStudioPrimeKeyboard.java` and `CustomStudioJapanesePrimeKeyboard.java`, both stubs now declare `implements StudioHostedKeyboard`, and step 1 of `build_studio.py` compiles the real `dex/studio_src/com/custom/gboard/StudioHostedKeyboard.java` alongside the stubs (without duplicating the interface or packaging stubs into `studio.dex`). The Smali implementations in `dex/studio_smali/com/custom/gboard/` declare:
```smali
.implements Lcom/custom/gboard/StudioHostedKeyboard;
```
and implement all 10 methods of [StudioHostedKeyboard.java](../../dex/studio_src/com/custom/gboard/StudioHostedKeyboard.java).

## 2. Dynamic Structural IME Hooking (`dex/PatchImeHooks.java`)

Instead of hardcoding obfuscated class names that break across Gboard updates, [PatchImeHooks.java](../../dex/PatchImeHooks.java) locates target classes across **all** input DEX files (`classes.dex`–`classes4.dex`) using structural markers:

| Target | Structural Marker | Patched Behavior |
| --- | --- | --- |
| `ImeDefCache` (`Laecp;`) | Contains string `"ImeDefCache.loadImeDefs"` | Intercepts the built immutable map right after `f(Z)` and before `Trace.endSection()`, calling `StudioSubtypeMux.augmentImeDefMap(Context, Map)` |
| `InputMethodEntryManager` (`Laefh;`) | Contains string `"enableInputMethodEntries is called before initialized"` | Finds `Context` field (`Laefh.j`), hooks private variant-label method (`au`) to call `StudioSubtypeMux.resolveVariantLabelForEntry(Context, Object)`, and hooks ready transition (`Z`) to call `StudioSubtypeMux.onEntryManagerReady(Context, Object)` |
| `JapanesePrimeKeyboard` | Exact descriptor `Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;` | Un-finals override points (`cF`, `e`, `eh`, `f`, `m`) so `CustomStudioJapanesePrimeKeyboard` can subclass it cleanly |

### Exact Hook Sites in `classes6.dex`
- `Laecp;->a`:
  ```smali
  invoke-static {v1, v0}, Lcom/custom/gboard/StudioSubtypeMux;->augmentImeDefMap(Landroid/content/Context;Ljava/util/Map;)Ljava/lang/Object;
  ```
- `Laefh;->au`:
  ```smali
  invoke-static {v0, v1}, Lcom/custom/gboard/StudioSubtypeMux;->resolveVariantLabelForEntry(Landroid/content/Context;Ljava/lang/Object;)Ljava/lang/CharSequence;
  ```
- `Laefh;->Z`:
  ```smali
  invoke-static {v1, v0}, Lcom/custom/gboard/StudioSubtypeMux;->onEntryManagerReady(Landroid/content/Context;Ljava/lang/Object;)V
  ```

### Relocating Classes Without Rebuilding Entire DEXes (`glt.py`)
In [glt.py](../../glt.py):
- `_build_studio_ime_hooks()` passes **all** Gboard DEX files to `PatchImeHooks <out_hooks_dex> <in_dex_1> ...`, caches results under `dex/.hooks_cache/` keyed by SHA-256 of all input DEXes + `PatchImeHooks.java`, and parses `DEX_TARGET=<idx>:<descriptor>` lines.
- `_strip_dex_classes_fast()` removes the relocated `class_def_item` and `class_data_item` ranges from each source DEX while preserving string/type/proto/field/method/`code_item` indices and 4-byte section alignment. (It only strips classes without `annotations_directory` or `static_values` in the tail.)
- This prevents duplicate `class_def` collisions when `classes6.dex` (`hooks.dex`) is appended.

## 3. Common Host Contract & Keyboard Subclasses

### `StudioHostedKeyboard` Interface
[StudioHostedKeyboard.java](../../dex/studio_src/com/custom/gboard/StudioHostedKeyboard.java) decouples `StudioKeyboardController` and `StudioRuleEngine` from any single Gboard base keyboard class:
- `getCurrentStates()` / `setKeyboardStates(long)` / `toggleKeyboardState(long, boolean)`
- `getLiveContextText()`
- `reloadBodyViewDef(int viewId)`
- `refreshMapperOnAttachedView(SoftKeyboardView, KeyMappingDef baseMap, KeyMappingDef overlayMap)`
- `applyDynamicOverlay(KeyMappingDef overlay)`
- `getActiveBaseMapping()` / `getActiveBodyViewDef()` / `getDefaultBodyViewId()`

### Concrete Smali Subclasses (`dex/studio_smali/com/custom/gboard/`)
| Class | Superclass | Purpose |
| --- | --- | --- |
| `CustomStudioPrimeKeyboard` | `LatinPrimeKeyboard` | Standard Latin / custom / dynamic / flick Studio keyboard host |
| `CustomStudioJapanesePrimeKeyboard` | `JapanesePrimeKeyboard` | Mozc Japanese Studio keyboard host (requires un-finaled `JapanesePrimeKeyboard` in `classes6.dex`) |
| `CustomStudioNumberModePrimeKeyboard` | `CustomStudioPrimeKeyboard` | Overrides `cQ(JJ)I` for 9-key / number-mode state announcements (`0x7f1402a2` / `0x7f1402a1`) |

### Lifecycle Wiring in `CustomStudioPrimeKeyboard` / `CustomStudioJapanesePrimeKeyboard`
1. **`<init>(Context, Laemr, KeyboardDef, ImeDef, Lafuk)`**: Calls `StudioKeyboardController.prepareInitialKeyboardDef(ctx, rawDef, imeDef, kbTypeName)` **before** calling `super.<init>(...)`, then constructs `new StudioKeyboardController(ctx, this, imeDef, preparedDef)`.
2. **`e(EditorInfo, Object)`**: `controller.beforeActivate` -> `super.e` -> `controller.afterActivate`.
3. **`eh(SoftKeyboardView, KeyboardViewDef)`**: When `viewDef.c == Lafuu.b` (body view), calls `controller.onBeforeBodyViewAttach` -> `super.eh` -> `controller.onAfterBodyViewAttach`.
4. **`ei(int, int, int, int)`**: `super.ei` -> `controller.onContextSelectionChanged(newSelStart, newSelEnd)`.
5. **`cF(long, long)`**: `super.cF` -> `controller.onStateChanged(oldState, newState)`.
6. **`f()`**: `controller.onDeactivate()` -> `super.f()`.
7. **`m(Lacjd)`**: Extracts `actionName`, `keyCode`, `data` -> `controller.preHandleEvent` (if consumed, returns `true`) -> `super.m` -> `controller.postHandleEvent`.

### How Gboard Instantiates Studio Keyboards
Inspection of `classes.dex` (`Ladwv`, `Laemf`, `Laemn`) confirmed:
- `Laemn.a(...)` first tries Hilt's `Laemf` (`HiltKeyboardFactory`).
- When `Laemf` returns `null`, `Laemn.a` falls back to `context.getClassLoader()` and reflectively invokes the 5-arg constructor `(Context, Laemr, KeyboardDef, ImeDef, Lafuk)` on `KeyboardDef.f`.
- Therefore custom subclasses must live in `classes5.dex` with public 5-arg constructors matching that exact signature.

## 4. Version-Agnostic Symbol Resolution & DEX Remapping

To patch newer Gboard versions without editing Smali or hardcoding obfuscated target names, `glt.py` now runs a pure-`dexlib2` resolution and remapping pipeline before injecting `classes5.dex` and `classes6.dex`:

1. **[ResolveGboardSymbols.java](../../dex/ResolveGboardSymbols.java)** (`--out <symbols.map> [--check] <in_dex...>`):
   - Resolves all canonical `18.6.3` baseline symbols purely by structural markers (zero hardcoded target obfuscated names) across all input DEXes.
   - Emits TSV records: `C` (class descriptors), `F` (fields), `FF` (flattened inner-class fields, e.g., `SoftKeyDef$Compose` flattened onto `SoftKeyDef` in `18.8.4+`), `M` (methods), `R` (5 Smali resource-ID literals), and `S` (3 reflective field-name strings).
   - Verified results: `18.6.3` matches `307/307` as an identity map (`0` warnings); `18.8.4` (`base_apks_new.apks`) matches `305/307` with `2` informational `WARN`s (`C:SoftKeyDef$Compose;` and `F:SoftKeyDef->f`) and `5` `FF` rewrite rules.
2. **[RemapDex.java](../../dex/RemapDex.java)**:
   - Rewrites a staging copy of `dex/studio.dex` (and `dynamic.dex`) using `DexBuilder` + `MutableMethodImplementation` (avoiding R8-stripped `dexlib2.rewriter.*` and `DexPool` classes in Termux `apktool.jar`).
   - Handles cyclic descriptor swaps, array descriptors, inherited field/method overrides, `Signature` annotations, `R` literal rewrites, `getDeclaredField`-scoped `S` register-alias string rewrites, and `FF` flattened-field rewrites (`iget-object` → `move-object`, nested `iget*` → outer `iget*`).
   - Preserves source `dex/studio.dex` untouched, keeps the DEX format version intact, and checks Adler-32/SHA-1/class count with zero dangling baseline refs.
3. **[PatchImeHooks.java](../../dex/PatchImeHooks.java)** (`--symbols <symbols.map>`):
   - Cross-checks structurally discovered `ImeDefCache`, `InputMethodEntryManager`, `Context` field, `initialized` field, and `JapanesePrimeKeyboard` lifecycle methods against `symbols.map` in both patch and `--check` modes.
   - On `18.8.4`, `classes6.dex` patches `Laevg;` (`ImeDefCache`), `Laexy;` (`InputMethodEntryManager`), and un-finals `JapanesePrimeKeyboard`'s resolved lifecycle methods (`cK`, `e`, `ep`, `f`, `m`).
4. **Runtime Token Discovery (`assets/gl_studio/runtime_tokens.json`)**:
   - `glt.py` discovers target-APK resource IDs (`base_prime_xml_id`, `base_prime_xml_ref`, `popup_rect_attr_id`, `popup_bubble_attr_id`, `input_area_id`, `softkey_label_id`, `default_keytop_layout_id`, `ja_alphabet_icon_id`) and bundles them in `assets/gl_studio/runtime_tokens.json`, consumed by `StudioThemeTokens`, `StudioRuntimeCompiler`, `StudioSubtypeMux`, `StockLayoutImporter`, and `StudioGuideView`.
