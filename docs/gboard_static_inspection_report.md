# Static Inspection Report: `base_apks.apks` (Google Gboard)

## Summary

Static analysis of `base_apks.apks` using REA and standard ELF/DEX tools (`readelf`, `jadx`). The archive is the split-packaged Google Keyboard (Gboard) targeting Android API 37.

| Attribute | Value |
| :--- | :--- |
| **Package Name** | `com.google.android.inputmethod.latin` (Original: `com.android.inputmethod.latin`) |
| **Version Name** | `18.6.3.1002251336-beta-arm64-v8a` |
| **Version Code** | `176071774` |
| **SDK Levels** | Min SDK: `29` (Android 10) \| Target SDK: `37` \| Compile SDK: `37` |
| **Architecture** | `arm64-v8a` |
| **Container Components** | `base.apk` (92.1 MB), `split_config.xhdpi.apk` (121.5 KB), `manifest.json`, `icon.png` |
| **DEX Payload** | 4 DEX files (`classes.dex` through `classes4.dex`) |
| **Native Libraries** | 14 ELF64 shared objects under `lib/arm64-v8a/` (~34.5 MB total) |

---

## 1. APK Container & Manifest Architecture

### 1.1 Container Structure
The `.apks` bundle follows the modern Android App Bundle split format:
- `base.apk` (92,105,631 bytes, SHA-256: `44317827faa865b8ad1c261e78dbeba58ee38f93e532e0e1ddb71feca912b0ed`): Contains core DEX code, compiled binary resources (`resources.arsc`), 8,743 obfuscated XML layouts, 139 binary protobuf configs, 25 hardware keyboard character maps (`.kcm`), and the 14 `arm64-v8a` native libraries.
- `split_config.xhdpi.apk` (121,562 bytes): Resource density split containing 118 zip entries total — 115 `res/` asset files (xhdpi 9-patch PNGs and WebP icons) plus `AndroidManifest.xml`, `resources.arsc`, and `stamp-cert-sha256` (whose compiled table entries are required alongside the `res/` files so split drawables do not resolve to `@null`).

### 1.2 Android Manifest Inspection (`decode_android_resources`)
REA's `decode_android_resources` provider extracted the full manifest facts:

- **Application Subclass**: `com.google.android.apps.inputmethod.latin.HiltLatinApp`
  - Flags: `android:extractNativeLibs="false"`, `android:gwpAsanMode="always"`, `android:enableOnBackInvokedCallback="true"`.
- **Primary InputMethodService**:
  - **Component**: `com.android.inputmethod.latin.LatinIME`
  - **Permission**: `android.permission.BIND_INPUT_METHOD`
  - **Intent Filter**: Action `android.view.InputMethod`
  - **Metadata**: `android.view.im` pointing to `@xml/method`
- **Text Service**:
  - **Component**: `com.android.inputmethod.latin.spellcheck.AndroidSpellCheckerService`
  - **Permission**: `android.permission.BIND_TEXT_SERVICE`
  - **Intent Filter**: `android.service.textservice.SpellCheckerService`
- **Hardware Keyboard Support**:
  - **Receiver**: `com.google.android.apps.inputmethod.libs.kcm.InputDeviceReceiver`
  - **Action**: `android.hardware.input.action.QUERY_KEYBOARD_LAYOUTS`
  - **Metadata**: Associated with `@xml/APKTOOL_DUMMYVAL_0x7f17082f` serving 25 script layouts (Sinhala, Thai, Devanagari, etc.).
- **App Startup Architecture**:
  - `MainProcessInitializationProvider` initializes 9 core modular systems before IME service start:
    1. `LatinAppInitializer`
    2. `AppDoctorInitializer`
    3. `AppStartTrackerInitializer`
    4. `FloggerInitializer`
    5. `CrashProtectorInitializer`
    6. `MetricsManagerInitializer`
    7. `DeviceStatusInitializer`
    8. `StrictModeInitializer`
    9. `UserUnlockMonitorInitializer`
  - Direct Boot: Supported via `ColdStartupTraceContentProvider` (`android:directBootAware="true"`, `initOrder=0x7fffffff`).

```mermaid
graph TD
    System[Android Window Manager / InputManager] -->|BIND_INPUT_METHOD| IME[com.android.inputmethod.latin.LatinIME]
    IME -->|Extends| BaseIME[defpackage.icl / aeht]
    BaseIME -->|onCreateInputView| IV[com.google.android.libraries.inputmethod.inputview.InputView]
    BaseIME -->|Instantiates| Fac[Delight5Facilitator]
    Fac -->|JNI Gateway| Decoder[com.google.android.keyboard.client.delight5.Decoder]
    Decoder -->|JniUtil / NativeLibHelper| NativeLib[libintegrated_shared_object.so]
```

---

## 2. Keyboard Parsing & Layout Loading

Decompiling with `jadx` shows three parts: metadata classes, an XML stream parser with include stacks, and an input event dispatcher.

### 2.1 Metadata Model (`com.google.android.libraries.inputmethod.metadata`)

The keyboard representation in Gboard is structured around seven primary metadata classes:

```
ImeDef (Top-Level Input Method Configuration)
  ├── stringId, className, language, languageTag
  ├── ProcessorsDef (Input Processor Pipelines)
  └── KeyboardGroupDef (Collection of Layouts for an IME)
        ├── OverrideKeyboardXmlConditionsDef (Dynamic form-factor & flag rules)
        └── KeyboardDef[] (Individual Keyboard Layouts)
              ├── className (Target Keyboard View/Logic class)
              ├── initialStates / persistentStates (Bitmask state flags)
              └── KeyboardViewDef[] (Layer Views: BODY, HEADER, ACCESSORY)
                    ├── MotionEventHandlerInfo[] (Touch & gesture handlers)
                    └── SoftKeyDef[] (Key Definitions)
                          ├── ActionDef[] (PRESS, LONG_PRESS, SLIDE, DOWN, UP)
                          └── SoftKeyDef$Compose (Popup & composed keys)
```

1. **`ImeDef`**: Top-level entry representing a single IME configuration (e.g. English US QWERTY). Holds language tags, default preferences, and a `KeyboardGroupDef`.
2. **`KeyboardGroupDef`**: Manages all keyboard states belonging to an IME (prime alphabetical keyboard, symbol keyboard, numeric pad, emoji board). Contains `OverrideKeyboardXmlConditionsDef` to adapt layouts dynamically to tablets, foldables, split-mode, or one-handed mode.
3. **`KeyboardDef`**: Defines an active keyboard layout. Stores `initialStates` and `persistentStates` (64-bit integer bitmasks encoding shift, caps lock, symbol mode, language-specific submodes), layout scaling factors, and an array of `KeyboardViewDef` objects.
4. **`KeyboardViewDef`**: Represents individual display surfaces (view types categorized in enum `afuu`: `BODY`, `HEADER`, `FLOATING_CANDIDATES`, `ACCESSORY`). Contains view identifiers and motion event handlers.
5. **`SoftKeyDef`**: Represents individual keys. Defines labels, icons, content descriptions, key codes, and pop-up key layouts (`SoftKeyDef$Compose`).
6. **`ActionDef`**: Represents actions triggered by interactions on soft keys (e.g., character insertion, text deletion, switching keyboard mode, launching voice typing). Supports distinct actions for press, release, slide left/right, and long press.
7. **`MetadataJsonAdapters`**: Moshi JSON adapters that allow dynamic, remote, or cached loading of keyboard layouts without compiling them directly to XML.

### 2.2 XML Stream Parser (`amzp`, `amzi`, `afsw`)

Gboard reads its 8,743 layout XML files through an internal streaming parser:
- **`amzp` (`XmlResourceParser` Stack)**: Custom parser implementing `XmlResourceParser`. Maintains three `ArrayDeque` stacks:
  - Stack of active `XmlResourceParser` instances.
  - Stack of resource IDs.
  - Stack of attribute and condition evaluation contexts.
  When an `<include href="...">` tag is encountered, `amzp` pushes the referenced XML resource onto the stack and resumes streaming without creating intermediate DOM trees. It also evaluates `<if>`, `<else>`, and conditional override tags.
- **`amzi`**: Pull-parser runner that inspects tag names and dispatches attributes to typed builders.
- **`afsw` (`KeyboardDef.Builder`)**: Implements `amzh` tag handling. Maps XML tags (`<keyboard>`, `<view>`, `<softkeys>`, `<key>`, `<key_mapping>`, `<motion_event_handler>`) directly into `KeyboardDef` and `KeyboardViewDef` models.

### 2.3 Input Event Flow & Dispatch

- User touch events hit `SoftKeyboardView`.
- Touch points, bounding boxes, pressure values, and velocities are encapsulated into an `acjd` (`Event`) object.
- The `Keyboard` class dispatches `acjd` through its handler pipeline:
  ```java
  public boolean m(acjd event);
  ```
- If the event corresponds to text typing, gestures, or handwriting, `acjd` transforms its spatial coordinates and timing parameters into an `awlg` protobuf payload sent to the native decoder via `Decoder.decodeNative()`.

### 2.4 Smali-Verified Parser, Popup & Handler Bindings
Direct inspection of decompiled Smali and resources confirmed four runtime contracts:
1. **Popup splitting (`afwb.smali`, `afqf.smali`)**: `Lafwb.k(AttributeSet)` reads `splitter` on `<softkey_list>` and `<unicode_range>`, not on `<softkeys>` (`Lafwb.g()`), and `Lafqf.o(Lasjt)` splits `data`/`popup_label`/`keycode`/`intention` for popup grids (`MaterialRectangularPopupView`).
2. **Default `popup_timing` (`afvo.smali`, `afvt.smali`)**: `SoftKeyDef.Builder` (`Lafvo`) initializes `k` (`Lafvt`) to `ON_GESTURE` (`Lafvt.c`), whereas native Latin character templates (`APKTOOL_DUMMYVAL_0x7f170ef3.xml`) explicitly override `popup_timing` to `ON_TOUCH` (`APKTOOL_DUMMYVAL_0x7f140ace`).
3. **Gesture/Swipe handlers (`LatinGestureMotionEventHandler.smali`, `LatinKeyboardLayoutHandler.smali`, `nzo.smali`, `qjp.smali`)**: `LatinPrimeKeyboard` (`APKTOOL_DUMMYVAL_0x7f170493.xml`) attaches `LatinMotionEventHandler`, `LatinPreemptiveDecodeHandler`, `LatinGestureMotionEventHandler`, `ScrubDeleteMotionEventHandler`, `InlineSuggestionScrubSpaceMotionEventHandler`, and `LatinKeyboardLayoutHandler` on `<view type="body">`. `LatinGestureMotionEventHandler` queries `findViewById(0x7f0b03ee)` (`@id/input_area`), while `qjp` extracts keys with `PRESS` (`Lafqb.a`) + `ALPHABET`/`DECODE`.
4. **Non-prime keyboard switching (`afuv.smali`, `lbd.smali`, `aeht.smali`)**: `SWITCH_TO_NON_PRIME_KEYBOARD` (`-0x272e`) and `SWITCH_KEYBOARD` (`-0x2714`) switch views; stock `?123` (`APKTOOL_DUMMYVAL_0x7f170f10.xml`) uses `-0x272e`, `disable_lift_to_tap="true"`, and `action_on_down="true"` for instant touch-down switching.

---

## 3. Native `lib/arm64-v8a/` Libraries Inspection

Inspection with REA tools (`inspect_native_exports`, `inspect_binary_hardening`, `inspect_elf_dependencies`) and `readelf` confirmed **14 shared objects** totaling ~34.5 MB.

### 3.1 Hardening & Security Audit

Static hardening analysis via REA across the binary images established the following posture:

| Library | NX Stack | RELRO | Stack Protector | FORTIFY | Stripped |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `libintegrated_shared_object.so` | **Enabled** | **Full (BIND_NOW)** | **Enabled (`__stack_chk_fail`)** | **Enabled (`__vsnprintf_chk`)** | **Yes (`SHT_SYMTAB` stripped)** |
| `libgraphics-core.so` | **Enabled** | **Full (BIND_NOW)** | **Enabled (`__stack_chk_fail`)** | Unknown (Stripped) | **Yes** |
| `libfilterframework_jni.so` | **Enabled** | **Full (BIND_NOW)** | **Enabled (`__stack_chk_fail`)** | Unknown (Stripped) | **Yes** |
| `libnative_crash_handler_jni.so` | **Enabled** | **Full (BIND_NOW)** | **Enabled (`__stack_chk_fail`)** | Unknown (Stripped) | **Yes** |
| `libjni_signalinitializer.so` | **Enabled** | **Full (BIND_NOW)** | **Enabled (`__stack_chk_fail`)** | Unknown (Stripped) | **Yes** |
| `libgrammar-checker_jni.so` | **Enabled** | **Full (BIND_NOW)** | **Enabled (`__stack_chk_fail`)** | Unknown (Stripped) | **Yes** |

*Note: Position Independent Executable (`PIE`) is marked `not_applicable` because these binaries are shared libraries (`ET_DYN`) rather than executables.*

### 3.2 Library Inventory & Functional Breakdown

```mermaid
graph LR
    subgraph Core Engine
        ISO[libintegrated_shared_object.so<br>33.99 MB]
    end

    subgraph Graphics & Hardware
        GC[libgraphics-core.so<br>243 KB]
        AGP[libandroidx.graphics.path.so<br>10 KB]
        FF[libfilterframework_jni.so<br>69 KB]
        IPU[libimage_processing_util_jni.so<br>32 KB]
        SU[libsurface_util_jni.so<br>4.9 KB]
    end

    subgraph Diagnostics & Telemetry
        NCH[libnative_crash_handler_jni.so<br>53 KB]
        JSI[libjni_signalinitializer.so<br>53 KB]
    end

    subgraph Trampolines / Stubs (18.5 KB each)
        GCK[libgrammar-checker_jni.so]
        ECM[libexpressive_concepts_model_less_predictor_jni_native.so]
        OPUS[libogg_opus_encoder.so]
        SC1[libscam_partition.so]
        SC2[libscam_partitioner.so]
        SC3[libscam_scorer.so]
    end

    ISO -.->|Contains all functions for| GCK
    ISO -.->|Contains all functions for| ECM
    ISO -.->|Contains all functions for| OPUS
    ISO -.->|Contains all functions for| SC1
```

#### 1. `libintegrated_shared_object.so` (Size: 33,995,120 bytes)
Gboard's single shared C++ library containing most of its core features:
- **Google Delight5 Keyboard Decoder**:
  - Touch spatial model & touch correction (`performKeyCorrectionNative`, `setKeyboardLayoutNative`).
  - Gesture / Swipe typing decoding (`decodeNative`, `preemptiveDecodeNative`).
  - Language modeling with Finite State Transducers (`decompressFstLanguageModelNative`, `loadLanguageModelNative`).
  - Candidate prediction and ranking (`overrideDecodedCandidatesNative`, `setRankerNative`).
- **Other Built-in Modules**:
  - **SODA (Speech On Device Architecture)**: High-performance on-device voice typing (`Soda_nativeAddTimestampedAudio`).
  - **Mozc**: Google's Japanese IME engine (`MozcJni_initialize`).
  - **HMM (Hidden Markov Model)**: Chinese Pinyin and Zhuyin stroke typing engines (`EngineFactory_initJNI`, `hmmgesture_JniUtil_initJNI`).
  - **SCAM / ScaNN (Scalable Nearest Neighbors)**: Vector search engine used for semantic sticker and emoji search.
  - **GenAI & SmartEdit**: MobileBERT TensorFlow Lite models for on-device rewrite suggestion, punctuation correction, and safety classification (`MobileBertIntentClassifier`).
  - **NGA (Next Generation Assistant) Typing Corrections**: Real-time context tracking and correction learning (`CorrectionsControllerNative`).
- **Dependencies (`DT_NEEDED`)**: `libdl.so`, `liblog.so`, `libaaudio.so`, `libjnigraphics.so`, `libm.so`, `libc.so`.
- **Exports**: 160 dynamic exports. Note that Delight5 decoder methods are registered dynamically inside `JNI_OnLoad` via `env->RegisterNatives()`.

#### 2. `libgraphics-core.so` (Size: 243,464 bytes)
AndroidX low-latency rendering library. Interacts with `SurfaceControl` and Android EGL/GLESv2 to render key press ripples and floating window surfaces without frame drops.
- **Dependencies**: `liblog.so`, `libEGL.so`, `libGLESv2.so`, `libandroid.so`, `libm.so`, `libdl.so`, `libc.so`.
- **Exports**: 3 (`nGetSolidBuffer`, `nGetQuadrantBuffer`, `JNI_OnLoad`).

#### 3. `libfilterframework_jni.so` (Size: 69,872 bytes)
High-performance image filtering framework (Sobel filters, chroma histograms, box blur, and RGB color space transforms) used by theme creation and camera input preview.
- **Exports**: 23 global JNI functions (`PerceptualSharpnessCalculator`, `FastBoxBlur`, `SobelOperator`, etc.).

#### 4. `libnative_crash_handler_jni.so` (Size: 53,640 bytes)
Google Primes native crash monitor. Catches POSIX signals (`SIGSEGV`, `SIGBUS`, `SIGFPE`, `SIGILL`) in a dedicated signal handling thread, dumps register states, and notifies Java before process termination.
- **Exports**: 5 JNI functions (`initializeSignalHandler`, `awaitSignal`, `unblockSignalHandler`, `doDiscardNativeCrashes`, `JNI_OnLoad`).

#### 5. `libjni_signalinitializer.so` (Size: 53,496 bytes)
Signal preservation utility ensuring that profiling tools (Simpleperf, Perfetto) do not clash with Gboard's internal signal handling.
- **Exports**: 1 (`ProfilingSignalUtils_nativePreserveSignals`).

#### 6. `libimage_processing_util_jni.so` (Size: 32,528 bytes)
AndroidX Camera utilities for converting `YUV_420_888` camera frames to Bitmap/ABGR and rotating pixel buffers. Used for live camera OCR/translation in Gboard.
- **Exports**: 8 JNI functions (`nativeConvertAndroid420ToBitmap`, `nativeCopyBetweenByteBufferAndBitmap`, etc.).

#### 7. `libandroidx.graphics.path.so` (Size: 10,320 bytes)
Hardware-accelerated Path evaluation for fluid gesture drawing curves.

#### 8. `libsurface_util_jni.so` (Size: 4,896 bytes)
Direct ANativeWindow buffer information querying.

#### 9–14. Trampoline Shims (Size: Exactly 18,528 bytes each)
Includes:
- `libgrammar-checker_jni.so`
- `libexpressive_concepts_model_less_predictor_jni_native.so`
- `libogg_opus_encoder.so`
- `libscam_partition.so`
- `libscam_partitioner.so`
- `libscam_scorer.so`

Each of these libraries is built as a stub/trampoline sharing the exact byte size (18,528 bytes) and exporting solely `JNI_OnLoad`. In Gboard's production build, all underlying implementations are consolidated directly into `libintegrated_shared_object.so`. The `NativeLibHelper` class transparently redirects calls targeting these libraries to the consolidated shared object.

---

## 4. Native Library Loading Mechanism (`NativeLibHelper`)

Inspection of `com.google.android.libraries.inputmethod.nativelib.NativeLibHelper` showed how Gboard loads its native libraries with a fallback:

```java
public static boolean c(String str, boolean z) {
    String str2 = (String) c.getOrDefault(str, str);
    if (str2.equals("integrated_shared_object")) {
        loadIntegratedSharedObjectLibrary(z);
        return true;
    }
    return f(str2, z);
}
```

### Loading Strategy:
1. **Name Mapping**: All module requests (`jni_delight5decoder`, `hmm`, `mozc`, `scam`, etc.) are aliased in a lookup map `c` to `"integrated_shared_object"`.
2. **ReLinker & System Fallback**:
   - Primary: Attempts `System.loadLibrary("integrated_shared_object")`.
   - Secondary: If `UnsatisfiedLinkError` occurs (frequent on OEM devices with split APK storage or extraction issues), `NativeLibHelper` executes a fallback extraction.
   - It opens the APK container via `ZipFile(sourceDir)`, locates `lib/arm64-v8a/libintegrated_shared_object.so`, streams it into a private application folder:
     `context.getFilesDir()/temp_lib_<versionCode>/libintegrated_shared_object.so`
   - Explicitly marks the extracted file read-only via `new File(target).setReadOnly()`, and loads it via `System.load(absolutePath)`.
3. **Telemetry & Notification**: Measures elapsed load time in milliseconds and emits an event `agka.f(IntegratedSharedObjectLoaded)` to release background threads waiting on decoder initialization.

---

## 5. Takeaways

1. **Single Combined Native Library**: Rather than shipping dozens of small JNI `.so` files, Gboard packs touch decoding, speech recognition, TFLite inference, vector search, and language models into one 34 MB binary (`libintegrated_shared_object.so`).
2. **Standard Binary Hardening**: All native libraries enable Full RELRO with BIND_NOW, Non-Executable Stack, Stack Canaries, FORTIFY checks, and stripped symbol tables.
3. **Protobuf JNI Boundary**: Methods in `Decoder.java` pass serialized `byte[]` payloads to C++ Delight5 code, avoiding fragile JNI struct coupling across versions.
4. **Conditional XML Templates**: Keyboard rendering uses a streaming XML parser (`amzp`) that resolves `<include>` files and device/mode conditions on the fly across phones, tablets, foldables, and hardware keyboards.
