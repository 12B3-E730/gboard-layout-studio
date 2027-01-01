import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.Reference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import java.io.File;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-dexlib2 structural symbol resolver for Gboard APKs (18.6.3, 18.8.4, and future releases).
 * Uses zero hardcoded obfuscated class/field/method names for the target DEX set.
 *
 * Usage:
 *   java -cp dex:<apktool.jar> ResolveGboardSymbols --out <symbols.map> <in_dex_1> [<in_dex_2> ...]
 *   java -cp dex:<apktool.jar> ResolveGboardSymbols --check <in_dex_1> [<in_dex_2> ...]
 *   java -cp dex:<apktool.jar> ResolveGboardSymbols --out <symbols.map> --check <in_dex_1> [<in_dex_2> ...]
 */
public final class ResolveGboardSymbols {

    // Canonical 18.6.3 baseline descriptors (keys in symbols.map only — never queried in target DEX!)
    private static final String C_EVENT = "Lacjd;";
    private static final String C_ENABLED_ENTRIES = "Laebw;";
    private static final String C_ENTRY_IFACE = "Laeby;";
    private static final String C_IME_DEF_CACHE = "Laecp;";
    private static final String C_ENTRY_IMPL = "Laecr;";
    private static final String C_ENTRY_MGR = "Laefh;";
    private static final String C_KB_DELEGATE = "Laemr;";
    private static final String C_KV_HELPER = "Laeok;";
    private static final String C_VIEWS_MAPPER = "Laepz;";
    private static final String C_ACTION_TYPE = "Lafqb;";
    private static final String C_ACTION_BUILDER = "Lafqf;";
    private static final String C_EXTRA_VALUES = "Lafqy;";
    private static final String C_IME_BUILDER = "Lafrf;";
    private static final String C_IME_FACTORY = "Lafrh;";
    private static final String C_INTENTION = "Lafrt;";
    private static final String C_KEY_DATA = "Lafru;";
    private static final String C_KEY_CODE = "Lafrv;";
    private static final String C_KM_BUILDER = "Lafse;";
    private static final String C_KB_BUILDER = "Lafsw;";
    private static final String C_RECENT_KEY_ENUM = "Laftc;";
    private static final String C_KB_STATE_HELPER = "Lafuf;";
    private static final String C_KB_STATE_UTIL = "Lafui;";
    private static final String C_KB_TYPE = "Lafuk;";
    private static final String C_DIR_ENUM = "Lafuo;";
    private static final String C_VIEW_TYPE_ENUM = "Lafuu;";
    private static final String C_SK_BUILDER = "Lafvo;";
    private static final String C_POPUP_TIMING = "Lafvt;";
    private static final String C_SLIDE_SENS = "Lafvu;";
    private static final String C_STATE_MAPPING = "Lafwj;";
    private static final String C_LANG_TAG = "Lajru;";
    private static final String C_SKV_LISTENER = "Lamrv;";
    private static final String C_XML_COND = "Lamyn;";
    private static final String C_LANG_COND = "Lamzc;";
    private static final String C_XML_VAR_BUILDER = "Lamzj;";
    private static final String C_XML_VAR_CTX = "Lamzl;";
    private static final String C_KV_COND = "Lamzm;";
    private static final String C_SUPPLIER = "Lasjx;";
    private static final String C_IMM_LIST = "Lasrk;";
    private static final String C_IMM_MAP = "Lasru;";
    private static final String C_DYN_MGR = "Ljlu;";
    private static final String C_A11Y_HELPER = "Lzgk;";

    // Stable non-obfuscated Gboard class names
    private static final String C_LATIN_PRIME = "Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;";
    private static final String C_JP_PRIME = "Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;";
    private static final String C_NUM_MODE = "Lcom/google/android/apps/inputmethod/latin/keyboard/LatinKeyboardWithNumberMode;";
    private static final String C_EDIT_WRAPPER = "Lcom/google/android/apps/inputmethod/libs/edittracker/EditTrackingImeWrapper;";
    private static final String C_ABSTRACT_KB = "Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;";
    private static final String C_KEYBOARD = "Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;";
    private static final String C_ACTION_DEF = "Lcom/google/android/libraries/inputmethod/metadata/ActionDef;";
    private static final String C_IME_DEF = "Lcom/google/android/libraries/inputmethod/metadata/ImeDef;";
    private static final String C_IME_LIST_DEF = "Lcom/google/android/libraries/inputmethod/metadata/ImeListDef;";
    private static final String C_IME_LIST_ITEM = "Lcom/google/android/libraries/inputmethod/metadata/ImeListItem;";
    private static final String C_KEY_MAPPING_DEF = "Lcom/google/android/libraries/inputmethod/metadata/KeyMappingDef;";
    private static final String C_KB_DEF = "Lcom/google/android/libraries/inputmethod/metadata/KeyboardDef;";
    private static final String C_KB_DEF_INFO = "Lcom/google/android/libraries/inputmethod/metadata/KeyboardDefInfo;";
    private static final String C_KB_GROUP_DEF = "Lcom/google/android/libraries/inputmethod/metadata/KeyboardGroupDef;";
    private static final String C_KB_SRC_XML = "Lcom/google/android/libraries/inputmethod/metadata/KeyboardSource$Xml;";
    private static final String C_KB_VIEW_DEF = "Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef;";
    private static final String C_KB_VIEW_HANDLER = "Lcom/google/android/libraries/inputmethod/metadata/KeyboardViewDef$MotionEventHandlerInfo;";
    private static final String C_OVERRIDE_XML = "Lcom/google/android/libraries/inputmethod/metadata/OverrideKeyboardXmlConditionsDef;";
    private static final String C_SK_DEF = "Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;";
    private static final String C_SK_COMPOSE = "Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef$Compose;";
    private static final String C_SKV = "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;";
    private static final String C_SKBV = "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;";

    // Studio classes owning R / S entries
    private static final String C_STUDIO_JP = "Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;";
    private static final String C_STUDIO_NUM = "Lcom/custom/gboard/CustomStudioNumberModePrimeKeyboard;";
    private static final String C_STUDIO_BRIDGE = "Lcom/custom/gboard/GboardBridge;";
    private static final String C_STUDIO_CTRL = "Lcom/custom/gboard/StudioKeyboardController;";
    private static final String C_STUDIO_COMPILER = "Lcom/custom/gboard/StudioRuntimeCompiler;";

    private static final String STATUS_MATCHED = "MATCHED";
    private static final String STATUS_MISSING = "MISSING";
    private static final String STATUS_AMBIGUOUS = "AMBIGUOUS";
    private static final String STATUS_WARN = "WARN";

    private static final class ReportEntry {
        final String key;
        final String status;
        final String detail;
        final boolean required;
        final String tsvLine;

        ReportEntry(String key, String status, String detail, boolean required, String tsvLine) {
            this.key = key;
            this.status = status;
            this.detail = detail;
            this.required = required;
            this.tsvLine = tsvLine;
        }
    }

    private static final class InsnInfo {
        final int offset;
        final Instruction ins;
        final String op;

        InsnInfo(int offset, Instruction ins) {
            this.offset = offset;
            this.ins = ins;
            this.op = ins.getOpcode().name;
        }
    }

    private final Map<String, ClassDef> classes = new HashMap<>();
    private final List<ClassDef> classList = new ArrayList<>();
    private final Map<String, String> classMap = new LinkedHashMap<>();
    private final List<ReportEntry> reports = new ArrayList<>();
    private final Set<String> reportedKeys = new HashSet<>();

    // Cached resolved class descriptors (target names)
    private String tEvent, tEnabledEntries, tEntryIface, tImeDefCache, tEntryImpl, tEntryMgr;
    private String tKbDelegate, tKvHelper, tViewsMapper, tActionType, tActionBuilder, tExtraValues;
    private String tImeBuilder, tImeFactory, tIntention, tKeyData, tKeyCode, tKmBuilder, tKbBuilder;
    private String tRecentKeyEnum, tKbStateHelper, tKbStateUtil, tKbType, tDirEnum, tViewTypeEnum;
    private String tSkBuilder, tPopupTiming, tSlideSens, tStateMapping, tLangTag, tSkvListener;
    private String tXmlCond, tLangCond, tXmlVarBuilder, tXmlVarCtx, tKvCond, tSupplier;
    private String tImmList, tImmMap, tDynMgr, tA11yHelper;
    private boolean hasSkCompose;

    // Cached resolved key fields/methods used by downstream anchors
    private String fSkbvKeysMap, fSkbvGroupsMap;
    private String mKbSetStates, mKbGetLabel, mKbGetHelper, mKbGetViewId, mKbToggleState, mKbReloadBody, mKbStateChanged;
    private String mSkBuilderReset, mSkBuilderResetBridge;
    private String mEntryMgrInitField, mEntryMgrUseSysLangField;
    private String mSkvIsShiftedMethod;
    private String mKeyDataField;
    private String mImeBuilderBuild;
    private String mXmlVarAddCond, mXmlVarBuild;

    private static List<Method> allMethods(ClassDef cd) {
        List<Method> out = new ArrayList<>();
        for (Object o : cd.getDirectMethods()) out.add((Method) o);
        for (Object o : cd.getVirtualMethods()) out.add((Method) o);
        return out;
    }

    private static List<Field> instanceFields(ClassDef cd) {
        List<Field> out = new ArrayList<>();
        for (Object o : cd.getInstanceFields()) out.add((Field) o);
        return out;
    }

    private static List<Field> staticFields(ClassDef cd) {
        List<Field> out = new ArrayList<>();
        for (Object o : cd.getStaticFields()) out.add((Field) o);
        return out;
    }

    private static List<InsnInfo> getInsns(Method m) {
        MethodImplementation impl = m.getImplementation();
        if (impl == null) return Collections.emptyList();
        List<InsnInfo> out = new ArrayList<>();
        int off = 0;
        for (Object o : impl.getInstructions()) {
            Instruction ins = (Instruction) o;
            out.add(new InsnInfo(off, ins));
            off += ins.getCodeUnits();
        }
        return out;
    }

    private static String jvmSig(MethodReference mr) {
        StringBuilder sb = new StringBuilder("(");
        for (Object p : mr.getParameterTypes()) sb.append(p);
        sb.append(')').append(mr.getReturnType());
        return sb.toString();
    }

    private static List<String> paramTypes(MethodReference mr) {
        List<String> out = new ArrayList<>();
        for (Object p : mr.getParameterTypes()) out.add(String.valueOf(p));
        return out;
    }

    private static boolean isStatic(Method m) {
        return Modifier.isStatic(m.getAccessFlags());
    }

    private static boolean isEnumClass(ClassDef cd) {
        return "Ljava/lang/Enum;".equals(cd.getSuperclass());
    }

    private static boolean isInterface(ClassDef cd) {
        return Modifier.isInterface(cd.getAccessFlags());
    }

    private static boolean isObfDesc(String desc) {
        if (desc == null || desc.length() < 3 || desc.charAt(0) != 'L' || desc.charAt(desc.length() - 1) != ';') {
            return false;
        }
        return desc.indexOf('/') < 0;
    }

    private static boolean isWideType(String desc) {
        return "J".equals(desc) || "D".equals(desc);
    }

    private static boolean methodContainsString(Method m, String needle) {
        for (InsnInfo ii : getInsns(m)) {
            if (ii.ins instanceof ReferenceInstruction) {
                ReferenceInstruction ri = (ReferenceInstruction) ii.ins;
                if (ri.getReferenceType() == 0 && needle.equals(String.valueOf(ri.getReference()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean classContainsString(ClassDef cd, String needle) {
        for (Method m : allMethods(cd)) {
            if (methodContainsString(m, needle)) return true;
        }
        return false;
    }

    private static boolean methodCallsMethod(Method m, String owner, String name, String sig) {
        for (InsnInfo ii : getInsns(m)) {
            if (ii.ins instanceof ReferenceInstruction) {
                Reference ref = ((ReferenceInstruction) ii.ins).getReference();
                if (ref instanceof MethodReference) {
                    MethodReference mr = (MethodReference) ref;
                    if (owner.equals(mr.getDefiningClass())
                            && (name == null || name.equals(mr.getName()))
                            && (sig == null || sig.equals(jvmSig(mr)))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean methodReadsOrWritesField(Method m, String owner, String name, String type) {
        for (InsnInfo ii : getInsns(m)) {
            if (ii.ins instanceof ReferenceInstruction) {
                Reference ref = ((ReferenceInstruction) ii.ins).getReference();
                if (ref instanceof FieldReference) {
                    FieldReference fr = (FieldReference) ref;
                    if (owner.equals(fr.getDefiningClass())
                            && (name == null || name.equals(fr.getName()))
                            && (type == null || type.equals(fr.getType()))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasMethod(ClassDef cd, Boolean wantStatic, String sig) {
        for (Method m : allMethods(cd)) {
            if (wantStatic != null && isStatic(m) != wantStatic) continue;
            if (sig.equals(jvmSig(m))) return true;
        }
        return false;
    }

    private static List<Method> methodsWithSig(ClassDef cd, Boolean wantStatic, String sig) {
        List<Method> out = new ArrayList<>();
        for (Method m : allMethods(cd)) {
            if (wantStatic != null && isStatic(m) != wantStatic) continue;
            if (sig.equals(jvmSig(m))) out.add(m);
        }
        return out;
    }

    private static List<Field> fieldsOfType(ClassDef cd, boolean isStaticField, String type) {
        List<Field> out = new ArrayList<>();
        Iterable<Field> src = isStaticField ? staticFields(cd) : instanceFields(cd);
        for (Field f : src) {
            if (type.equals(f.getType())) out.add(f);
        }
        return out;
    }

    private static Field findField(ClassDef cd, String name, String type) {
        if (cd == null) return null;
        for (Field f : instanceFields(cd)) {
            if (f.getName().equals(name) && (type == null || type.equals(f.getType()))) return f;
        }
        for (Field f : staticFields(cd)) {
            if (f.getName().equals(name) && (type == null || type.equals(f.getType()))) return f;
        }
        return null;
    }

    private static Method findMethodByRef(ClassDef cd, String name, String sig) {
        if (cd == null) return null;
        for (Method m : allMethods(cd)) {
            if (m.getName().equals(name) && sig.equals(jvmSig(m))) return m;
        }
        return null;
    }

    private static int[] getInvokeRegs(Instruction ins) {
        if (ins instanceof FiveRegisterInstruction) {
            FiveRegisterInstruction f = (FiveRegisterInstruction) ins;
            int count = f.getRegisterCount();
            int[] all = {f.getRegisterC(), f.getRegisterD(), f.getRegisterE(), f.getRegisterF(), f.getRegisterG()};
            return Arrays.copyOf(all, Math.min(count, 5));
        }
        if (ins instanceof RegisterRangeInstruction) {
            RegisterRangeInstruction r = (RegisterRangeInstruction) ins;
            int count = r.getRegisterCount();
            int start = r.getStartRegister();
            int[] out = new int[count];
            for (int i = 0; i < count; i++) out[i] = start + i;
            return out;
        }
        return new int[0];
    }

    private static List<String> getInvokeArgTypes(MethodReference mr, boolean isStaticCall) {
        List<String> ps = paramTypes(mr);
        if (isStaticCall) return ps;
        List<String> out = new ArrayList<>(ps.size() + 1);
        out.add(mr.getDefiningClass());
        out.addAll(ps);
        return out;
    }

    /**
     * Parses enum constants mapped from <clinit>: constantName -> staticFieldName.
     */
    private Map<String, String> parseEnumConstants(ClassDef cd) {
        Map<String, String> map = new LinkedHashMap<>();
        if (cd == null || !isEnumClass(cd)) return map;
        Method clinit = findMethodByRef(cd, "<clinit>", "()V");
        if (clinit == null) return map;
        List<InsnInfo> insns = getInsns(clinit);
        Map<Integer, String> regStr = new HashMap<>();
        Map<Integer, String> regEnumName = new HashMap<>();
        for (InsnInfo ii : insns) {
            String op = ii.op;
            if (op.startsWith("const-string") && ii.ins instanceof OneRegisterInstruction && ii.ins instanceof ReferenceInstruction) {
                int r = ((OneRegisterInstruction) ii.ins).getRegisterA();
                regStr.put(r, String.valueOf(((ReferenceInstruction) ii.ins).getReference()));
            } else if (op.startsWith("move-object") && ii.ins instanceof TwoRegisterInstruction) {
                TwoRegisterInstruction tr = (TwoRegisterInstruction) ii.ins;
                if (regStr.containsKey(tr.getRegisterB())) regStr.put(tr.getRegisterA(), regStr.get(tr.getRegisterB()));
                else regStr.remove(tr.getRegisterA());
                if (regEnumName.containsKey(tr.getRegisterB())) regEnumName.put(tr.getRegisterA(), regEnumName.get(tr.getRegisterB()));
                else regEnumName.remove(tr.getRegisterA());
            } else if (op.startsWith("invoke-direct") && ii.ins instanceof ReferenceInstruction) {
                MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                if ("<init>".equals(mr.getName())
                        && (cd.getType().equals(mr.getDefiningClass()) || "Ljava/lang/Enum;".equals(mr.getDefiningClass()))
                        && !paramTypes(mr).isEmpty() && "Ljava/lang/String;".equals(paramTypes(mr).get(0))) {
                    int[] regs = getInvokeRegs(ii.ins);
                    if (regs.length >= 2 && regStr.containsKey(regs[1])) {
                        regEnumName.put(regs[0], regStr.get(regs[1]));
                    }
                }
            } else if (op.startsWith("sput-object") && ii.ins instanceof OneRegisterInstruction && ii.ins instanceof ReferenceInstruction) {
                FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                if (cd.getType().equals(fr.getDefiningClass()) && cd.getType().equals(fr.getType())) {
                    int r = ((OneRegisterInstruction) ii.ins).getRegisterA();
                    String name = regEnumName.get(r);
                    if (name != null) map.put(name, fr.getName());
                }
            }
        }
        return map;
    }

    /**
     * Tracks parameter-to-field assignments in a constructor.
     * Returns map: 0-based parameter index -> instance field name on cd.
     */
    private Map<Integer, FieldReference> parseCtorParamToField(ClassDef cd, Method ctor) {
        Map<Integer, FieldReference> out = new LinkedHashMap<>();
        MethodImplementation impl = ctor.getImplementation();
        if (impl == null) return out;
        int totalRegs = impl.getRegisterCount();
        List<String> params = paramTypes(ctor);
        int paramSlots = 1; // this
        for (String p : params) paramSlots += isWideType(p) ? 2 : 1;
        int p0 = totalRegs - paramSlots;
        Map<Integer, Integer> regToParam = new HashMap<>();
        int slot = p0 + 1;
        for (int i = 0; i < params.size(); i++) {
            regToParam.put(slot, i);
            slot += isWideType(params.get(i)) ? 2 : 1;
        }
        for (InsnInfo ii : getInsns(ctor)) {
            String op = ii.op;
            if (op.startsWith("move") && !op.startsWith("move-result") && !op.startsWith("move-exception")
                    && ii.ins instanceof TwoRegisterInstruction) {
                TwoRegisterInstruction tr = (TwoRegisterInstruction) ii.ins;
                int dst = tr.getRegisterA();
                int src = tr.getRegisterB();
                if (regToParam.containsKey(src)) regToParam.put(dst, regToParam.get(src));
                else regToParam.remove(dst);
            } else if (op.startsWith("iput") && ii.ins instanceof TwoRegisterInstruction && ii.ins instanceof ReferenceInstruction) {
                TwoRegisterInstruction tr = (TwoRegisterInstruction) ii.ins;
                FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                if (cd.getType().equals(fr.getDefiningClass())) {
                    Integer pIdx = regToParam.get(tr.getRegisterA());
                    if (pIdx != null && !out.containsKey(pIdx)) {
                        out.put(pIdx, fr);
                    }
                }
            }
        }
        return out;
    }

    /**
     * Tracks simple local register origin for field reads (`iget* this.field`) into an `invoke-direct <init>(...)`
     * call on `targetOwner`. Returns map: 0-based constructor parameter index -> FieldReference read from builder.
     */
    private Map<Integer, FieldReference> traceBuilderFieldsPassedToCtor(
            Method method, String builderType, String targetOwner, String targetSig) {
        Map<Integer, FieldReference> out = new LinkedHashMap<>();
        MethodImplementation impl = method.getImplementation();
        if (impl == null) return out;
        int totalRegs = impl.getRegisterCount();
        int paramSlots = isStatic(method) ? 0 : 1;
        for (String p : paramTypes(method)) paramSlots += isWideType(p) ? 2 : 1;
        int p0 = totalRegs - paramSlots;

        Map<Integer, FieldReference> regField = new HashMap<>();
        Set<Integer> thisRegs = new HashSet<>();
        if (!isStatic(method) && builderType.equals(method.getDefiningClass())) {
            thisRegs.add(p0);
        }
        int slot = isStatic(method) ? p0 : p0 + 1;
        for (String pt : paramTypes(method)) {
            if (builderType.equals(pt)) thisRegs.add(slot);
            slot += isWideType(pt) ? 2 : 1;
        }

        // First collect builder->target call sites; prefer the earliest direct invocation with exact sig.
        for (InsnInfo ii : getInsns(method)) {
            String op = ii.op;
            if (op.startsWith("move") && !op.startsWith("move-result") && !op.startsWith("move-exception")
                    && ii.ins instanceof TwoRegisterInstruction) {
                TwoRegisterInstruction tr = (TwoRegisterInstruction) ii.ins;
                int dst = tr.getRegisterA();
                int src = tr.getRegisterB();
                if (thisRegs.contains(src)) thisRegs.add(dst);
                else thisRegs.remove(dst);
                if (regField.containsKey(src)) regField.put(dst, regField.get(src));
                else regField.remove(dst);
            } else if (op.startsWith("iget") && ii.ins instanceof TwoRegisterInstruction && ii.ins instanceof ReferenceInstruction) {
                TwoRegisterInstruction tr = (TwoRegisterInstruction) ii.ins;
                FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                if (builderType.equals(fr.getDefiningClass()) && thisRegs.contains(tr.getRegisterB())) {
                    regField.put(tr.getRegisterA(), fr);
                } else {
                    regField.remove(tr.getRegisterA());
                }
            } else if ((op.startsWith("invoke-direct") || op.startsWith("invoke-static"))
                    && ii.ins instanceof ReferenceInstruction) {
                MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                if (targetOwner.equals(mr.getDefiningClass())
                        && "<init>".equals(mr.getName())
                        && (targetSig == null || targetSig.equals(jvmSig(mr)))) {
                    int[] regs = getInvokeRegs(ii.ins);
                    List<String> ps = paramTypes(mr);
                    int rIdx = 1; // skip receiver
                    for (int pi = 0; pi < ps.size() && rIdx < regs.length; pi++) {
                        FieldReference fr = regField.get(regs[rIdx]);
                        if (fr != null) out.put(pi, fr);
                        rIdx += isWideType(ps.get(pi)) ? 2 : 1;
                    }
                    if (!out.isEmpty()) return out;
                }
            } else if (ii.ins instanceof OneRegisterInstruction
                    && (op.startsWith("const") || op.startsWith("new-") || op.startsWith("sget")
                    || op.startsWith("move-result") || op.startsWith("aget")
                    || op.startsWith("add-") || op.startsWith("sub-") || op.startsWith("mul-")
                    || op.startsWith("div-") || op.startsWith("and-") || op.startsWith("or-")
                    || op.startsWith("xor-") || op.startsWith("int-to-") || op.startsWith("long-to-"))) {
                int dst = ((OneRegisterInstruction) ii.ins).getRegisterA();
                regField.remove(dst);
                thisRegs.remove(dst);
            }
        }
        return out;
    }

    /**
     * Finds fields assigned from XML attribute strings (e.g., `"inline_composing"` -> `iput-boolean this.h`)
     * within a class's methods. Uses a small forward scan after each matching const-string.
     */
    private Map<String, FieldReference> parseXmlAttrFields(ClassDef cd, Set<String> attrNames) {
        Map<String, FieldReference> out = new LinkedHashMap<>();
        for (Method m : allMethods(cd)) {
            List<InsnInfo> insns = getInsns(m);
            for (int i = 0; i < insns.size(); i++) {
                InsnInfo ii = insns.get(i);
                if (!ii.op.startsWith("const-string") || !(ii.ins instanceof ReferenceInstruction)) continue;
                String s = String.valueOf(((ReferenceInstruction) ii.ins).getReference());
                if (!attrNames.contains(s) || out.containsKey(s)) continue;
                // Check next ~14 instructions for `iput*` on cd before another tracked attr string
                for (int j = i + 1; j < Math.min(insns.size(), i + 18); j++) {
                    InsnInfo nj = insns.get(j);
                    if (nj.op.startsWith("const-string") && nj.ins instanceof ReferenceInstruction) {
                        String nextStr = String.valueOf(((ReferenceInstruction) nj.ins).getReference());
                        if (attrNames.contains(nextStr)) break;
                    }
                    if (nj.op.startsWith("iput") && nj.ins instanceof ReferenceInstruction) {
                        FieldReference fr = (FieldReference) ((ReferenceInstruction) nj.ins).getReference();
                        if (cd.getType().equals(fr.getDefiningClass())) {
                            out.put(s, fr);
                            break;
                        }
                    }
                }
            }
        }
        return out;
    }

    private void loadDexFiles(List<File> files) throws Exception {
        Opcodes ops = new Opcodes(35, 0);
        for (File f : files) {
            if (!f.isFile()) {
                throw new IllegalArgumentException("DEX file not found: " + f.getPath());
            }
            var cont = DexFileFactory.loadDexContainer(f, ops);
            for (Object enObj : cont.getDexEntryNames()) {
                String en = (String) enObj;
                DexBackedDexFile df = cont.getEntry(en).getDexFile();
                int count = df.classSection.size();
                for (int i = 0; i < count; i++) {
                    ClassDef cd = (ClassDef) df.classSection.get(i);
                    String type = cd.getType();
                    // Never match our own injected classes when scanning an already-patched APK
                    if (type.startsWith("Lcom/custom/gboard/")) continue;
                    if (!classes.containsKey(type)) {
                        classes.put(type, cd);
                        classList.add(cd);
                    }
                }
            }
        }
    }

    private void addReport(String key, String status, String detail, boolean required, String tsvLine) {
        if (!reportedKeys.add(key)) return;
        reports.add(new ReportEntry(key, status, detail, required, tsvLine));
    }

    private String recordClass(String oldDesc, List<String> candidates, boolean required, String reason) {
        LinkedHashSet<String> uniq = new LinkedHashSet<>(candidates);
        if (uniq.size() == 1) {
            String target = uniq.iterator().next();
            classMap.put(oldDesc, target);
            addReport("C:" + oldDesc, STATUS_MATCHED, target + " (" + reason + ")", required,
                    "C\t" + oldDesc + "\t" + target);
            return target;
        }
        if (uniq.isEmpty()) {
            addReport("C:" + oldDesc, required ? STATUS_MISSING : STATUS_WARN,
                    "no match (" + reason + ")", required, null);
        } else {
            addReport("C:" + oldDesc, required ? STATUS_AMBIGUOUS : STATUS_WARN,
                    "matches=" + uniq + " (" + reason + ")", required, null);
        }
        return null;
    }

    private String recordClassSingle(String oldDesc, String candidate, boolean required, String reason) {
        if (candidate != null && classes.containsKey(candidate)) {
            return recordClass(oldDesc, Collections.singletonList(candidate), required, reason);
        }
        return recordClass(oldDesc, Collections.emptyList(), required, reason);
    }

    private String recordField(String oldOwner, String oldName, String oldType,
                               List<String> candidates, boolean required, String reason) {
        String key = "F:" + oldOwner + "->" + oldName + ":" + oldType;
        LinkedHashSet<String> uniq = new LinkedHashSet<>(candidates);
        if (uniq.size() == 1) {
            String target = uniq.iterator().next();
            addReport(key, STATUS_MATCHED, target + " (" + reason + ")", required,
                    "F\t" + oldOwner + "\t" + oldName + "\t" + oldType + "\t" + target);
            return target;
        }
        if (uniq.isEmpty()) {
            addReport(key, required ? STATUS_MISSING : STATUS_WARN,
                    "no match (" + reason + ")", required, null);
        } else {
            addReport(key, required ? STATUS_AMBIGUOUS : STATUS_WARN,
                    "matches=" + uniq + " (" + reason + ")", required, null);
        }
        return null;
    }

    private String recordFieldRef(String oldOwner, String oldName, String oldType,
                                  FieldReference fr, boolean required, String reason) {
        if (fr == null) return recordField(oldOwner, oldName, oldType, Collections.emptyList(), required, reason);
        return recordField(oldOwner, oldName, oldType, Collections.singletonList(fr.getName()), required, reason);
    }

    private String recordFieldRef(String oldOwner, String oldName, String oldType,
                                  Field f, boolean required, String reason) {
        if (f == null) return recordField(oldOwner, oldName, oldType, Collections.emptyList(), required, reason);
        return recordField(oldOwner, oldName, oldType, Collections.singletonList(f.getName()), required, reason);
    }

    private String recordMethod(String oldOwner, String oldName, String oldSig,
                                List<String> candidates, boolean required, String reason) {
        String key = "M:" + oldOwner + "->" + oldName + oldSig;
        LinkedHashSet<String> uniq = new LinkedHashSet<>(candidates);
        if (uniq.size() == 1) {
            String target = uniq.iterator().next();
            addReport(key, STATUS_MATCHED, target + " (" + reason + ")", required,
                    "M\t" + oldOwner + "\t" + oldName + "\t" + oldSig + "\t" + target);
            return target;
        }
        if (uniq.isEmpty()) {
            addReport(key, required ? STATUS_MISSING : STATUS_WARN,
                    "no match (" + reason + ")", required, null);
        } else {
            addReport(key, required ? STATUS_AMBIGUOUS : STATUS_WARN,
                    "matches=" + uniq + " (" + reason + ")", required, null);
        }
        return null;
    }

    private void recordMethodExact(String oldOwner, String oldName, String oldSig,
                                   String targetOwner, Boolean wantStatic, String targetSig,
                                   boolean required, String reason) {
        ClassDef cd = targetOwner == null ? null : classes.get(targetOwner);
        if (cd == null) {
            recordMethod(oldOwner, oldName, oldSig, Collections.emptyList(), required, reason + "; owner missing");
            return;
        }
        List<String> names = new ArrayList<>();
        for (Method m : methodsWithSig(cd, wantStatic, targetSig)) names.add(m.getName());
        recordMethod(oldOwner, oldName, oldSig, names, required, reason);
    }

    private void recordMethodCtor(String oldOwner, String oldSig, String targetOwner, String targetSig, String reason) {
        ClassDef cd = targetOwner == null ? null : classes.get(targetOwner);
        Method ctor = cd == null ? null : findMethodByRef(cd, "<init>", targetSig);
        recordMethod(oldOwner, "<init>", oldSig,
                ctor == null ? Collections.emptyList() : Collections.singletonList("<init>"), true, reason);
    }

    private void recordRes(String studioClass, String oldHex, List<Integer> candidates, String reason) {
        String key = "R:" + studioClass + ":" + oldHex;
        LinkedHashSet<Integer> uniq = new LinkedHashSet<>(candidates);
        if (uniq.size() == 1) {
            String newHex = String.format("0x%08x", uniq.iterator().next());
            addReport(key, STATUS_MATCHED, newHex + " (" + reason + ")", true,
                    "R\t" + studioClass + "\t" + oldHex + "\t" + newHex);
        } else if (uniq.isEmpty()) {
            addReport(key, STATUS_MISSING, "no match (" + reason + ")", true, null);
        } else {
            List<String> hexes = new ArrayList<>();
            for (int v : uniq) hexes.add(String.format("0x%08x", v));
            addReport(key, STATUS_AMBIGUOUS, "matches=" + hexes + " (" + reason + ")", true, null);
        }
    }

    private void recordStr(String studioClass, String oldLit, List<String> candidates, String reason) {
        String key = "S:" + studioClass + ":" + oldLit;
        LinkedHashSet<String> uniq = new LinkedHashSet<>(candidates);
        if (uniq.size() == 1) {
            String newLit = uniq.iterator().next();
            addReport(key, STATUS_MATCHED, "\"" + newLit + "\" (" + reason + ")", true,
                    "S\t" + studioClass + "\t" + oldLit + "\t" + newLit);
        } else if (uniq.isEmpty()) {
            addReport(key, STATUS_MISSING, "no match (" + reason + ")", true, null);
        } else {
            addReport(key, STATUS_AMBIGUOUS, "matches=" + uniq + " (" + reason + ")", true, null);
        }
    }

    private void resolveAll() {
        resolveClasses();
        resolveFields();
        resolveMethods();
        resolveResourceIds();
        resolveReflectiveStrings();
    }

    // ==================== PHASE 1: CLASSES ====================

    private void resolveClasses() {
        ClassDef latinPrime = classes.get(C_LATIN_PRIME);
        ClassDef jpPrime = classes.get(C_JP_PRIME);
        ClassDef numMode = classes.get(C_NUM_MODE);
        ClassDef abstractKb = classes.get(C_ABSTRACT_KB);
        ClassDef keyboard = classes.get(C_KEYBOARD);
        ClassDef actionDef = classes.get(C_ACTION_DEF);
        ClassDef imeDef = classes.get(C_IME_DEF);
        ClassDef kbDef = classes.get(C_KB_DEF);
        ClassDef kbGroupDef = classes.get(C_KB_GROUP_DEF);
        ClassDef kbViewDef = classes.get(C_KB_VIEW_DEF);
        ClassDef skDef = classes.get(C_SK_DEF);
        ClassDef skCompose = classes.get(C_SK_COMPOSE);
        ClassDef skv = classes.get(C_SKV);
        ClassDef skbv = classes.get(C_SKBV);
        hasSkCompose = (skCompose != null);

        // 1. KeyboardDelegate & KeyboardType from LatinPrimeKeyboard.<init>
        {
            List<String> delCands = new ArrayList<>();
            List<String> typeCands = new ArrayList<>();
            if (latinPrime != null) {
                for (Method m : allMethods(latinPrime)) {
                    if (!"<init>".equals(m.getName())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() == 5
                            && "Landroid/content/Context;".equals(ps.get(0))
                            && C_KB_DEF.equals(ps.get(2))
                            && C_IME_DEF.equals(ps.get(3))) {
                        delCands.add(ps.get(1));
                        typeCands.add(ps.get(4));
                    }
                }
            }
            tKbDelegate = recordClass(C_KB_DELEGATE, delCands, true, "LatinPrimeKeyboard.<init> param 2");
            tKbType = recordClass(C_KB_TYPE, typeCands, true, "LatinPrimeKeyboard.<init> param 5");
        }

        // 2. KeyboardViewType & Direction enums from KeyboardViewDef.<init>
        {
            List<String> vtCands = new ArrayList<>();
            List<String> dirCands = new ArrayList<>();
            if (kbViewDef != null) {
                for (Method m : allMethods(kbViewDef)) {
                    if (!"<init>".equals(m.getName())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() == 9
                            && "I".equals(ps.get(0))
                            && "Z".equals(ps.get(2))
                            && "I".equals(ps.get(3))
                            && "Z".equals(ps.get(4))
                            && "Z".equals(ps.get(5))
                            && C_KEY_MAPPING_DEF.equals(ps.get(7))
                            && ("[" + C_KB_VIEW_HANDLER).equals(ps.get(8))) {
                        vtCands.add(ps.get(1));
                        dirCands.add(ps.get(6));
                    }
                }
            }
            tViewTypeEnum = recordClass(C_VIEW_TYPE_ENUM, vtCands, true, "KeyboardViewDef.<init> param 2");
            tDirEnum = recordClass(C_DIR_ENUM, dirCands, true, "KeyboardViewDef.<init> param 7");
        }

        // 3. RememberRecentKey enum from KeyboardDef
        {
            List<String> cands = new ArrayList<>();
            if (kbDef != null) {
                for (Field f : instanceFields(kbDef)) {
                    ClassDef fcd = classes.get(f.getType());
                    if (fcd != null && isEnumClass(fcd)) cands.add(f.getType());
                }
            }
            tRecentKeyEnum = recordClass(C_RECENT_KEY_ENUM, cands, true, "unique enum field on KeyboardDef");
        }

        // 4. ActionType enum from ActionDef
        {
            List<String> cands = new ArrayList<>();
            if (actionDef != null) {
                for (Field f : instanceFields(actionDef)) {
                    ClassDef fcd = classes.get(f.getType());
                    if (fcd != null && isEnumClass(fcd)) {
                        Map<String, String> ec = parseEnumConstants(fcd);
                        if (ec.containsKey("PRESS") && ec.containsKey("LONG_PRESS")) {
                            cands.add(f.getType());
                        }
                    }
                }
            }
            tActionType = recordClass(C_ACTION_TYPE, cands, true, "PRESS/LONG_PRESS enum field on ActionDef");
        }

        // 5. ImmutableList (ActionDef.<init> param 1) & ImmutableMap (KeyboardGroupDef.<init> param 11)
        {
            List<String> listCands = new ArrayList<>();
            if (actionDef != null) {
                for (Method m : allMethods(actionDef)) {
                    if (!"<init>".equals(m.getName())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() == 14 && ps.get(0).equals(tActionType) && ps.get(1).equals(ps.get(11))) {
                        listCands.add(ps.get(1));
                    }
                }
            }
            tImmList = recordClass(C_IMM_LIST, listCands, true, "ActionDef.<init> keyDatas/popupLabels list type");

            List<String> mapCands = new ArrayList<>();
            if (kbGroupDef != null) {
                for (Method m : allMethods(kbGroupDef)) {
                    if (!"<init>".equals(m.getName())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() == 13 && C_OVERRIDE_XML.equals(ps.get(12))) {
                        mapCands.add(ps.get(11));
                    }
                }
            }
            tImmMap = recordClass(C_IMM_MAP, mapCands, true, "KeyboardGroupDef.<init> param 12");
        }

        // 6. LanguageTag from ImeDef.<init> param 3
        {
            List<String> cands = new ArrayList<>();
            if (imeDef != null) {
                for (Method m : allMethods(imeDef)) {
                    if (!"<init>".equals(m.getName())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() >= 6 && C_KB_GROUP_DEF.equals(ps.get(5))) {
                        cands.add(ps.get(3));
                    }
                }
            }
            tLangTag = recordClass(C_LANG_TAG, cands, true, "ImeDef.<init> param 4");
        }

        // 7. ExtraValues from ImeDef field with (I, String)->CharSequence
        {
            List<String> cands = new ArrayList<>();
            if (imeDef != null) {
                for (Field f : instanceFields(imeDef)) {
                    if (!isObfDesc(f.getType())) continue;
                    ClassDef fcd = classes.get(f.getType());
                    if (fcd != null && hasMethod(fcd, false, "(ILjava/lang/String;)Ljava/lang/CharSequence;")) {
                        cands.add(f.getType());
                    }
                }
            }
            tExtraValues = recordClass(C_EXTRA_VALUES, cands, true, "ImeDef field with (ILjava/lang/String;)Ljava/lang/CharSequence;");
        }

        // 8. AccessibilityHelper from AbstractKeyboard ()->X calling u()Z
        {
            List<String> cands = new ArrayList<>();
            if (abstractKb != null) {
                for (Method m : allMethods(abstractKb)) {
                    if (isStatic(m) || !paramTypes(m).isEmpty()) continue;
                    String rt = m.getReturnType();
                    if (!isObfDesc(rt)) continue;
                    ClassDef rcd = classes.get(rt);
                    if (rcd != null && isInterface(rcd) && hasMethod(rcd, false, "()Z")) {
                        // Prefer interface with many a11y methods (disambiguates from callback interfaces)
                        if (rcd.getVirtualMethods() instanceof java.util.Collection
                                && ((java.util.Collection<?>) rcd.getVirtualMethods()).size() >= 10) {
                            cands.add(rt);
                        } else {
                            int vmCount = allMethods(rcd).size();
                            if (vmCount >= 10) cands.add(rt);
                        }
                    }
                }
            }
            tA11yHelper = recordClass(C_A11Y_HELPER, cands, true, "AbstractKeyboard ()->X a11y interface");
        }

        // 9. KeyboardViewHelper from Keyboard (ViewType, Z)->X
        {
            List<String> cands = new ArrayList<>();
            if (keyboard != null && tViewTypeEnum != null) {
                String sig = "(" + tViewTypeEnum + "Z)";
                for (Method m : allMethods(keyboard)) {
                    if (!isStatic(m) && jvmSig(m).startsWith(sig) && isObfDesc(m.getReturnType())) {
                        cands.add(m.getReturnType());
                    }
                }
            }
            tKvHelper = recordClass(C_KV_HELPER, cands, true, "Keyboard (ViewType, Z)->X return type");
        }

        // 10. SoftKeyViewsMapper from KeyboardViewHelper field holding SoftKeyboardView + >=2 KeyMappingDef
        {
            List<String> cands = new ArrayList<>();
            if (tKvHelper != null) {
                ClassDef kvHelper = classes.get(tKvHelper);
                if (kvHelper != null) {
                    for (Field f : instanceFields(kvHelper)) {
                        if (!isObfDesc(f.getType())) continue;
                        ClassDef fcd = classes.get(f.getType());
                        if (fcd == null) continue;
                        if (fieldsOfType(fcd, false, C_SKBV).size() == 1
                                && fieldsOfType(fcd, false, C_KEY_MAPPING_DEF).size() >= 2) {
                            cands.add(f.getType());
                        }
                    }
                }
            }
            tViewsMapper = recordClass(C_VIEWS_MAPPER, cands, true, "KeyboardViewHelper field with SoftKeyboardView + 2 KeyMappingDef");
        }

        // 11. StateMapping value (Lafwj;) from SoftKeyViewsMapper.updateSoftKeyViews check-cast / [J + (J)Object
        {
            List<String> cands = new ArrayList<>();
            if (tViewsMapper != null) {
                ClassDef vm = classes.get(tViewsMapper);
                if (vm != null) {
                    for (Method m : allMethods(vm)) {
                        if (!methodContainsString(m, "SoftKeyViewsMapper.updateSoftKeyViews")) continue;
                        for (InsnInfo ii : getInsns(m)) {
                            if (ii.op.equals("check-cast") && ii.ins instanceof ReferenceInstruction) {
                                String t = String.valueOf(((ReferenceInstruction) ii.ins).getReference());
                                if (!isObfDesc(t)) continue;
                                ClassDef tcd = classes.get(t);
                                if (tcd != null
                                        && fieldsOfType(tcd, false, "[J").size() == 1
                                        && hasMethod(tcd, false, "(J)Ljava/lang/Object;")) {
                                    cands.add(t);
                                }
                            }
                        }
                    }
                }
            }
            tStateMapping = recordClass(C_STATE_MAPPING, cands, true, "KeyMappingDef SparseArray value with [J and (J)Object");
        }

        // 12. PopupTiming & SlideSensitivity enums (from SoftKeyDef$Compose if present, else SoftKeyDef)
        {
            ClassDef holder = hasSkCompose ? skCompose : skDef;
            List<String> ptCands = new ArrayList<>();
            List<String> ssCands = new ArrayList<>();
            if (holder != null) {
                for (Field f : instanceFields(holder)) {
                    ClassDef fcd = classes.get(f.getType());
                    if (fcd == null || !isEnumClass(fcd)) continue;
                    Map<String, String> ec = parseEnumConstants(fcd);
                    if (ec.size() == 3 && ec.containsKey("NONE") && ec.containsKey("ON_TOUCH") && ec.containsKey("ON_GESTURE")) {
                        ptCands.add(f.getType());
                    }
                    if (ec.size() == 5 && ec.containsKey("ABSOLUTE") && ec.containsKey("HIGH")
                            && ec.containsKey("NORMAL") && ec.containsKey("LESS") && ec.containsKey("NO_SLIDE")) {
                        ssCands.add(f.getType());
                    }
                }
            }
            tPopupTiming = recordClass(C_POPUP_TIMING, ptCands, true,
                    (hasSkCompose ? "SoftKeyDef$Compose" : "SoftKeyDef") + " NONE/ON_TOUCH/ON_GESTURE enum");
            tSlideSens = recordClass(C_SLIDE_SENS, ssCands, true,
                    (hasSkCompose ? "SoftKeyDef$Compose" : "SoftKeyDef") + " ABSOLUTE/HIGH/NORMAL/LESS/NO_SLIDE enum");
        }

        // 13. ImeDefCache, InputMethodEntryManager, EnabledInputMethodEntriesNotification
        {
            List<String> cacheCands = new ArrayList<>();
            List<String> mgrCands = new ArrayList<>();
            List<String> enCands = new ArrayList<>();
            List<String> imeBuilderCands = new ArrayList<>();
            List<String> actionBuilderCands = new ArrayList<>();
            List<String> kmBuilderCands = new ArrayList<>();
            List<String> kbBuilderCands = new ArrayList<>();
            List<String> skBuilderCands = new ArrayList<>();
            List<String> intentionCands = new ArrayList<>();
            List<String> keyCodeCands = new ArrayList<>();
            List<String> kbStateHelperCands = new ArrayList<>();

            for (ClassDef cd : classList) {
                String t = cd.getType();
                if (!isObfDesc(t)) continue;

                if (classContainsString(cd, "ImeDefCache.loadImeDefs")) cacheCands.add(t);
                if (classContainsString(cd, "enableInputMethodEntries is called before initialized")) mgrCands.add(t);
                if (classContainsString(cd, "EnabledInputMethodEntriesNotification")) enCands.add(t);

                if (classContainsString(cd, "inline_composing")
                        && hasMethod(cd, false, "(Ljava/lang/String;)" + C_IME_DEF)) {
                    imeBuilderCands.add(t);
                }
                if (tActionType != null
                        && tImmList != null
                        && hasMethod(cd, false, "()" + C_ACTION_DEF)
                        && fieldsOfType(cd, false, tActionType).size() == 1
                        && fieldsOfType(cd, false, tImmList).size() >= 2
                        && hasMethod(cd, false, "([I)V")) {
                    actionBuilderCands.add(t);
                }
                if (hasMethod(cd, false, "()" + C_KEY_MAPPING_DEF)
                        && hasMethod(cd, false, "(I" + C_SK_DEF + "[J)V")) {
                    kmBuilderCands.add(t);
                }
                if (hasMethod(cd, false, "()" + C_KB_DEF)
                        && hasMethod(cd, false, "(Landroid/content/Context;I)V")) {
                    kbBuilderCands.add(t);
                }
                if (hasMethod(cd, false, "()" + C_SK_DEF)
                        && hasMethod(cd, false, "(ILjava/lang/CharSequence;)V")
                        && hasMethod(cd, false, "(II)V")
                        && hasMethod(cd, false, "(" + C_ACTION_DEF + ")V")) {
                    skBuilderCands.add(t);
                }
                if (isEnumClass(cd)) {
                    Map<String, String> ec = parseEnumConstants(cd);
                    if (ec.size() == 4 && ec.containsKey("DECODE") && ec.containsKey("COMMIT")
                            && ec.containsKey("D") && ec.containsKey("C")) {
                        intentionCands.add(t);
                    }
                }
                if (hasMethod(cd, true, "(Ljava/lang/String;)I")
                        && hasMethod(cd, true, "(ILjava/lang/String;)Ljava/lang/String;")) {
                    for (Method m : methodsWithSig(cd, true, "(Ljava/lang/String;)I")) {
                        if (methodContainsString(m, "KEYCODE_")) {
                            keyCodeCands.add(t);
                            break;
                        }
                    }
                }
                if (hasMethod(cd, true, "(Ljava/lang/String;)J")
                        && hasMethod(cd, true, "(JLjava/lang/String;)Ljava/lang/String;")) {
                    for (Method m : methodsWithSig(cd, true, "(Ljava/lang/String;)J")) {
                        if (methodContainsString(m, "Undefined Keyboard State: %s")) {
                            kbStateHelperCands.add(t);
                            break;
                        }
                    }
                }
            }

            tImeDefCache = recordClass(C_IME_DEF_CACHE, cacheCands, true, "contains \"ImeDefCache.loadImeDefs\"");
            tEntryMgr = recordClass(C_ENTRY_MGR, mgrCands, true, "contains \"enableInputMethodEntries is called before initialized\"");
            tEnabledEntries = recordClass(C_ENABLED_ENTRIES, enCands, true, "contains \"EnabledInputMethodEntriesNotification\"");
            tImeBuilder = recordClass(C_IME_BUILDER, imeBuilderCands, true, "inline_composing + (String)->ImeDef");
            tActionBuilder = recordClass(C_ACTION_BUILDER, actionBuilderCands, true, "()->ActionDef + ActionType field");
            tKmBuilder = recordClass(C_KM_BUILDER, kmBuilderCands, true, "()->KeyMappingDef + (I,SoftKeyDef,[J)->V");
            tKbBuilder = recordClass(C_KB_BUILDER, kbBuilderCands, true, "()->KeyboardDef + (Context,I)->V");
            tSkBuilder = recordClass(C_SK_BUILDER, skBuilderCands, true, "()->SoftKeyDef + label/icon/action setters");
            tIntention = recordClass(C_INTENTION, intentionCands, true, "DECODE/COMMIT/D/C enum");
            tKeyCode = recordClass(C_KEY_CODE, keyCodeCands, true, "static (String)->I with \"KEYCODE_\" + (I,String)->String");
            tKbStateHelper = recordClass(C_KB_STATE_HELPER, kbStateHelperCands, true, "static (String)->J with \"Undefined Keyboard State: %s\" + (J,String)->String");
        }

        // 14. ImeDef builder factory (static (ImeDef)->ImeDef$Builder)
        {
            List<String> cands = new ArrayList<>();
            if (tImeBuilder != null) {
                String sig = "(" + C_IME_DEF + ")" + tImeBuilder;
                for (ClassDef cd : classList) {
                    if (isObfDesc(cd.getType()) && hasMethod(cd, true, sig)) cands.add(cd.getType());
                }
            }
            tImeFactory = recordClass(C_IME_FACTORY, cands, true, "static (ImeDef)->ImeDef$Builder");
        }

        // 15. Event & KeyData from LatinPrimeKeyboard (X)->Z where X has ActionType field and ()->KeyData
        {
            List<String> evCands = new ArrayList<>();
            List<String> kdCands = new ArrayList<>();
            if (latinPrime != null && tActionType != null && tIntention != null) {
                for (Method m : allMethods(latinPrime)) {
                    if (isStatic(m) || !"Z".equals(m.getReturnType())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() != 1 || !isObfDesc(ps.get(0))) continue;
                    ClassDef ev = classes.get(ps.get(0));
                    if (ev == null || fieldsOfType(ev, false, tActionType).size() != 1) continue;
                    for (Method em : allMethods(ev)) {
                        if (isStatic(em) || !paramTypes(em).isEmpty() || !isObfDesc(em.getReturnType())) continue;
                        ClassDef kd = classes.get(em.getReturnType());
                        if (kd != null
                                && fieldsOfType(kd, false, tIntention).size() == 1
                                && fieldsOfType(kd, false, "Ljava/lang/Object;").size() == 1
                                && hasMethod(kd, false, "(I" + tIntention + "Ljava/lang/Object;I)V")) {
                            evCands.add(ev.getType());
                            kdCands.add(kd.getType());
                        }
                    }
                }
            }
            tEvent = recordClass(C_EVENT, evCands, true, "LatinPrimeKeyboard (X)Z param with ActionType + ()->KeyData");
            tKeyData = recordClass(C_KEY_DATA, kdCands, true, "Event ()->KeyData with I/Intention/Object");
        }

        // 16. KeyboardState utility (called from LatinKeyboardWithNumberMode (JJ)->I)
        {
            List<String> cands = new ArrayList<>();
            if (numMode != null) {
                for (Method m : methodsWithSig(numMode, false, "(JJ)I")) {
                    for (InsnInfo ii : getInsns(m)) {
                        if (ii.op.startsWith("invoke-static") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            String owner = mr.getDefiningClass();
                            if (!isObfDesc(owner)) continue;
                            ClassDef ocd = classes.get(owner);
                            if (ocd != null && hasMethod(ocd, true, "(JJ)I") && hasMethod(ocd, true, "(J)Z")) {
                                cands.add(owner);
                            }
                        }
                    }
                }
            }
            tKbStateUtil = recordClass(C_KB_STATE_UTIL, cands, true, "static (JJ)I + (J)Z helper called by LatinKeyboardWithNumberMode");
        }

        // 17. InputMethodEntry interface (Laeby;) from EnabledEntriesHolder dump check-cast / EntryManager
        {
            List<String> cands = new ArrayList<>();
            if (tEnabledEntries != null) {
                ClassDef ee = classes.get(tEnabledEntries);
                if (ee != null) {
                    for (Method m : allMethods(ee)) {
                        if (!"dump".equals(m.getName())) continue;
                        for (InsnInfo ii : getInsns(m)) {
                            if ("check-cast".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                                String t = String.valueOf(((ReferenceInstruction) ii.ins).getReference());
                                ClassDef tcd = classes.get(t);
                                if (tcd != null && isInterface(tcd) && isObfDesc(t)) cands.add(t);
                            }
                        }
                    }
                }
            }
            tEntryIface = recordClass(C_ENTRY_IFACE, cands, true, "interface cast in EnabledInputMethodEntriesNotification.dump");
        }

        // 18. XmlVarBuilder (Laefh (Lajru, String)->X), InputMethodEntry impl (Laefh (ImeDef, Lajru, XmlVarBuilder)->X),
        //     XmlVarContext (XmlVarBuilder ()->X), XmlCondition (XmlVarBuilder (X)->V)
        {
            List<String> vbCands = new ArrayList<>();
            if (tEntryMgr != null && tLangTag != null) {
                ClassDef em = classes.get(tEntryMgr);
                String prefix = "(" + tLangTag + "Ljava/lang/String;)";
                if (em != null) {
                    for (Method m : allMethods(em)) {
                        if (!isStatic(m) && jvmSig(m).startsWith(prefix) && isObfDesc(m.getReturnType())) {
                            ClassDef rcd = classes.get(m.getReturnType());
                            if (rcd != null && !isInterface(rcd)
                                    && hasMethod(rcd, false, "(Ljava/lang/String;Z)V")
                                    && hasMethod(rcd, false, "(I)V")
                                    && hasMethod(rcd, false, "(Ljava/lang/String;)V")) {
                                vbCands.add(m.getReturnType());
                            }
                        }
                    }
                }
            }
            tXmlVarBuilder = recordClass(C_XML_VAR_BUILDER, vbCands, true, "EntryManager (LangTag,String)->X");

            List<String> implCands = new ArrayList<>();
            if (tEntryMgr != null && tLangTag != null && tXmlVarBuilder != null) {
                ClassDef em = classes.get(tEntryMgr);
                String prefix = "(" + C_IME_DEF + tLangTag + tXmlVarBuilder + ")";
                if (em != null) {
                    for (Method m : allMethods(em)) {
                        if (!isStatic(m) && jvmSig(m).startsWith(prefix) && isObfDesc(m.getReturnType())) {
                            implCands.add(m.getReturnType());
                        }
                    }
                }
            }
            tEntryImpl = recordClass(C_ENTRY_IMPL, implCands, true, "EntryManager (ImeDef,LangTag,XmlVarBuilder)->X");

            List<String> ctxCands = new ArrayList<>();
            List<String> condCands = new ArrayList<>();
            if (tXmlVarBuilder != null) {
                ClassDef vb = classes.get(tXmlVarBuilder);
                if (vb != null) {
                    for (Method m : allMethods(vb)) {
                        if (!isStatic(m) && paramTypes(m).isEmpty() && isObfDesc(m.getReturnType())) {
                            ctxCands.add(m.getReturnType());
                        }
                        if (!isStatic(m) && "V".equals(m.getReturnType())
                                && paramTypes(m).size() == 1 && isObfDesc(paramTypes(m).get(0))) {
                            ClassDef pc = classes.get(paramTypes(m).get(0));
                            if (pc != null && isInterface(pc)) condCands.add(pc.getType());
                        }
                    }
                }
            }
            tXmlVarCtx = recordClass(C_XML_VAR_CTX, ctxCands, true, "XmlVarBuilder ()->X");
            tXmlCond = recordClass(C_XML_COND, condCands, true, "XmlVarBuilder (interface)->V");
        }

        // 19. LanguageCondition (Lamzc;) & KeyValueCondition (Lamzm;)
        {
            List<String> lcCands = new ArrayList<>();
            if (tEntryMgr != null && tLangTag != null && tXmlVarBuilder != null) {
                ClassDef em = classes.get(tEntryMgr);
                String sig = "(" + tLangTag + "Ljava/lang/String;)" + tXmlVarBuilder;
                if (em != null) {
                    for (Method m : methodsWithSig(em, false, sig)) {
                        for (InsnInfo ii : getInsns(m)) {
                            if (ii.op.startsWith("invoke-direct") && ii.ins instanceof ReferenceInstruction) {
                                MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                                if ("<init>".equals(mr.getName())
                                        && jvmSig(mr).equals("(" + tLangTag + ")V")
                                        && isObfDesc(mr.getDefiningClass())) {
                                    lcCands.add(mr.getDefiningClass());
                                }
                            }
                        }
                    }
                }
            }
            tLangCond = recordClass(C_LANG_COND, lcCands, true, "new X(LangTag) inside EntryManager (LangTag,String)->XmlVarBuilder");

            List<String> kvcCands = new ArrayList<>();
            if (tXmlVarBuilder != null) {
                ClassDef vb = classes.get(tXmlVarBuilder);
                if (vb != null) {
                    for (Method m : allMethods(vb)) {
                        if (!methodContainsString(m, "variant")) continue;
                        for (InsnInfo ii : getInsns(m)) {
                            if (ii.op.startsWith("invoke-direct") && ii.ins instanceof ReferenceInstruction) {
                                MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                                if ("<init>".equals(mr.getName())
                                        && "(Ljava/lang/String;Ljava/lang/String;)V".equals(jvmSig(mr))
                                        && isObfDesc(mr.getDefiningClass())) {
                                    kvcCands.add(mr.getDefiningClass());
                                }
                            }
                        }
                    }
                }
            }
            tKvCond = recordClass(C_KV_COND, kvcCands, true, "new X(String,String) in XmlVarBuilder \"variant\" method");
        }

        // 20. Supplier interface (Lasjx;) shared field on SoftKeyView & SoftKeyboardView
        {
            List<String> cands = new ArrayList<>();
            if (skv != null && skbv != null) {
                Set<String> skvTypes = new HashSet<>();
                for (Field f : instanceFields(skv)) skvTypes.add(f.getType());
                for (Field f : instanceFields(skbv)) {
                    String ft = f.getType();
                    if (!skvTypes.contains(ft) || !isObfDesc(ft)) continue;
                    ClassDef fcd = classes.get(ft);
                    if (fcd != null && isInterface(fcd) && hasMethod(fcd, false, "()Ljava/lang/Object;")) {
                        cands.add(ft);
                    }
                }
            }
            tSupplier = recordClass(C_SUPPLIER, cands, true, "shared interface field on SoftKeyView & SoftKeyboardView with ()->Object");
        }

        // 21. SoftKeyViewListener interface (Lamrv;) implemented by SoftKeyboardView, setter param on SoftKeyView
        {
            List<String> cands = new ArrayList<>();
            if (skv != null && skbv != null) {
                Set<String> skbvIfaces = new HashSet<>();
                for (Object io : skbv.getInterfaces()) skbvIfaces.add(String.valueOf(io));
                for (Method m : allMethods(skv)) {
                    if (isStatic(m) || !"V".equals(m.getReturnType())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() != 1) continue;
                    String p0 = ps.get(0);
                    if (skbvIfaces.contains(p0) && isObfDesc(p0)
                            && methodCallsMethod(m, C_SKV, "setOnTouchListener", "(Landroid/view/View$OnTouchListener;)V")) {
                        cands.add(p0);
                    }
                }
            }
            tSkvListener = recordClass(C_SKV_LISTENER, cands, true, "SoftKeyboardView interface passed to SoftKeyView listener setter");
        }

        // 22. DynamicKeyMappingManager (Ljlu; -> Ljre; in 18.8.4)
        {
            List<String> cands = new ArrayList<>();
            if (tSkBuilder != null && tActionBuilder != null && tKmBuilder != null) {
                for (ClassDef cd : classList) {
                    if (!isObfDesc(cd.getType())) continue;
                    if (fieldsOfType(cd, false, tSkBuilder).size() == 1
                            && fieldsOfType(cd, false, tActionBuilder).size() == 1
                            && fieldsOfType(cd, false, tKmBuilder).size() == 1
                            && fieldsOfType(cd, false, C_KEY_MAPPING_DEF).size() == 1) {
                        cands.add(cd.getType());
                    }
                }
            }
            tDynMgr = recordClass(C_DYN_MGR, cands, false, "DynamicKeyMappingManager holder (optional for DynamicRuleEngine)");
        }

        // Optional diagnostic for SoftKeyDef$Compose when flattened in newer Gboard builds
        if (hasSkCompose) {
            recordClassSingle(C_SK_COMPOSE, C_SK_COMPOSE, false, "present");
        } else {
            addReport("C:" + C_SK_COMPOSE, STATUS_WARN,
                    "flattened into SoftKeyDef (expected on 18.8.4+)", false, null);
        }
    }

    // ==================== PHASE 2: FIELDS ====================

    private void resolveFields() {
        // --- Event (Lacjd;) ---
        if (tEvent != null && tActionType != null) {
            ClassDef ev = classes.get(tEvent);
            recordField(C_EVENT, "a", C_ACTION_TYPE,
                    ev == null ? Collections.emptyList() : fieldNames(fieldsOfType(ev, false, tActionType)),
                    true, "unique ActionType field");
        } else {
            recordField(C_EVENT, "a", C_ACTION_TYPE, Collections.emptyList(), true, "Event/ActionType missing");
        }

        // --- ImeDefCache (Laecp;) ---
        {
            List<String> dCands = new ArrayList<>();
            List<String> eCands = new ArrayList<>();
            if (tImeDefCache != null) {
                ClassDef cd = classes.get(tImeDefCache);
                if (cd != null) {
                    // Find Map fields initialized in <init>; first is resolved cache (d), second is pending futures (e).
                    // Cross-check: pending map's values() are cancelled in the cancel-futures helper / clear() clears d.
                    Method init = null;
                    for (Method m : allMethods(cd)) {
                        if ("<init>".equals(m.getName())) { init = m; break; }
                    }
                    List<String> mapOrder = new ArrayList<>();
                    if (init != null) {
                        for (InsnInfo ii : getInsns(init)) {
                            if ("iput-object".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                                FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                                if (tImeDefCache.equals(fr.getDefiningClass()) && "Ljava/util/Map;".equals(fr.getType())) {
                                    if (!mapOrder.contains(fr.getName())) mapOrder.add(fr.getName());
                                }
                            }
                        }
                    }
                    if (mapOrder.size() == 2) {
                        // Also confirm via "clear()" method reading d and helper calling Future.cancel
                        String fClear = null;
                        for (Method m : allMethods(cd)) {
                            if (methodContainsString(m, "clear()")) {
                                for (InsnInfo ii : getInsns(m)) {
                                    if ("iget-object".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                                        FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                                        if (tImeDefCache.equals(fr.getDefiningClass()) && "Ljava/util/Map;".equals(fr.getType())) {
                                            fClear = fr.getName();
                                        }
                                    }
                                }
                            }
                        }
                        if (fClear != null && mapOrder.contains(fClear)) {
                            dCands.add(fClear);
                            for (String fn : mapOrder) if (!fn.equals(fClear)) eCands.add(fn);
                        } else {
                            dCands.add(mapOrder.get(0));
                            eCands.add(mapOrder.get(1));
                        }
                    }
                }
            }
            recordField(C_IME_DEF_CACHE, "d", "Ljava/util/Map;", dCands, true, "ImeDefCache resolved cache map");
            recordField(C_IME_DEF_CACHE, "e", "Ljava/util/Map;", eCands, true, "ImeDefCache pending futures map");
        }

        // --- InputMethodEntryManager (Laefh;) ---
        {
            ClassDef em = tEntryMgr == null ? null : classes.get(tEntryMgr);
            recordField(C_ENTRY_MGR, "j", "Landroid/content/Context;",
                    em == null ? Collections.emptyList() : fieldNames(fieldsOfType(em, false, "Landroid/content/Context;")),
                    true, "unique Context field");

            List<String> initFlagCands = new ArrayList<>();
            if (em != null) {
                for (Method m : allMethods(em)) {
                    if (!methodContainsString(m, "Notify InputMethodEntryManager initialized")) continue;
                    Set<String> puts = new LinkedHashSet<>();
                    for (InsnInfo ii : getInsns(m)) {
                        if ("iput-boolean".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                            FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tEntryMgr.equals(fr.getDefiningClass())) puts.add(fr.getName());
                        }
                    }
                    if (puts.size() == 1) {
                        initFlagCands.addAll(puts);
                    } else {
                        for (String fn : puts) {
                            Field ff = findField(em, fn, "Z");
                            if (ff != null && Modifier.isVolatile(ff.getAccessFlags())) {
                                initFlagCands.add(fn);
                            }
                        }
                    }
                }
            }
            mEntryMgrInitField = recordField(C_ENTRY_MGR, "t", "Z", initFlagCands, true,
                    "boolean written in \"Notify InputMethodEntryManager initialized\"");
            recordField(C_ENTRY_MGR, "u", C_IME_DEF_CACHE,
                    (em == null || tImeDefCache == null) ? Collections.emptyList() : fieldNames(fieldsOfType(em, false, tImeDefCache)),
                    true, "unique ImeDefCache field");
            recordField(C_ENTRY_MGR, "v", C_IME_LIST_DEF,
                    em == null ? Collections.emptyList() : fieldNames(fieldsOfType(em, false, C_IME_LIST_DEF)),
                    true, "unique ImeListDef field");

            // Track useSystemLanguage boolean field (used to identify ai() -> aj())
            if (em != null && tEnabledEntries != null) {
                for (Method m : allMethods(em)) {
                    if (!methodContainsString(m, "Skip persist enabled input method entries")) continue;
                    for (InsnInfo ii : getInsns(m)) {
                        if ("iget-boolean".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                            FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tEntryMgr.equals(fr.getDefiningClass())) {
                                mEntryMgrUseSysLangField = fr.getName();
                                break;
                            }
                        }
                    }
                }
            }
        }

        // --- KeyboardViewHelper (Laeok;) ---
        {
            ClassDef kh = tKvHelper == null ? null : classes.get(tKvHelper);
            recordField(C_KV_HELPER, "a", C_KB_VIEW_DEF,
                    kh == null ? Collections.emptyList() : fieldNames(fieldsOfType(kh, false, C_KB_VIEW_DEF)),
                    true, "unique KeyboardViewDef field");
            recordField(C_KV_HELPER, "f", C_VIEWS_MAPPER,
                    (kh == null || tViewsMapper == null) ? Collections.emptyList() : fieldNames(fieldsOfType(kh, false, tViewsMapper)),
                    true, "unique SoftKeyViewsMapper field");
        }

        // --- SoftKeyViewsMapper (Laepz;) ---
        {
            ClassDef vm = tViewsMapper == null ? null : classes.get(tViewsMapper);
            recordField(C_VIEWS_MAPPER, "c", C_SKBV,
                    vm == null ? Collections.emptyList() : fieldNames(fieldsOfType(vm, false, C_SKBV)),
                    true, "unique SoftKeyboardView field");
            recordField(C_VIEWS_MAPPER, "f", "J",
                    vm == null ? Collections.emptyList() : fieldNames(fieldsOfType(vm, false, "J")),
                    true, "unique long states field");
            // g is cleared alongside Future.cancel(false) in cancel/reset ()V; d is the other KeyMappingDef field
            List<String> gCands = new ArrayList<>();
            List<String> dCands = new ArrayList<>();
            if (vm != null) {
                List<String> allKm = fieldNames(fieldsOfType(vm, false, C_KEY_MAPPING_DEF));
                if (allKm.size() == 2) {
                    String clearedWithCancel = null;
                    for (Method m : allMethods(vm)) {
                        if (!paramTypes(m).isEmpty() || !"V".equals(m.getReturnType())) continue;
                        if (methodContainsString(m, "SoftKeyViewsMapper.updateSoftKeyViews")) continue;
                        boolean callsCancel = false;
                        String kmPut = null;
                        for (InsnInfo ii : getInsns(m)) {
                            if (ii.op.startsWith("invoke-interface") && ii.ins instanceof ReferenceInstruction) {
                                MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                                if ("cancel".equals(mr.getName()) && "(Z)Z".equals(jvmSig(mr))) callsCancel = true;
                            } else if ("iput-object".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                                FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                                if (tViewsMapper.equals(fr.getDefiningClass()) && C_KEY_MAPPING_DEF.equals(fr.getType())) {
                                    kmPut = fr.getName();
                                }
                            }
                        }
                        if (callsCancel && kmPut != null) clearedWithCancel = kmPut;
                    }
                    if (clearedWithCancel != null && allKm.contains(clearedWithCancel)) {
                        gCands.add(clearedWithCancel);
                        for (String fn : allKm) if (!fn.equals(clearedWithCancel)) dCands.add(fn);
                    }
                }
            }
            recordField(C_VIEWS_MAPPER, "d", C_KEY_MAPPING_DEF, dCands, true, "overlay KeyMappingDef field");
            recordField(C_VIEWS_MAPPER, "g", C_KEY_MAPPING_DEF, gCands, true, "pending/base KeyMappingDef cleared on cancel");
        }

        // --- Enums ---
        recordEnumConstants(C_ACTION_TYPE, tActionType,
                new String[][]{{"a", "PRESS"}, {"b", "LONG_PRESS"}, {"c", "SLIDE_UP"}, {"d", "SLIDE_DOWN"},
                        {"e", "SLIDE_LEFT"}, {"f", "SLIDE_RIGHT"}, {"g", "DOUBLE_TAP"}});
        recordEnumConstants(C_INTENTION, tIntention, new String[][]{{"c", "DECODE"}, {"d", "COMMIT"}});
        recordEnumConstants(C_POPUP_TIMING, tPopupTiming, new String[][]{{"a", "NONE"}, {"b", "ON_TOUCH"}, {"c", "ON_GESTURE"}});
        recordEnumConstants(C_SLIDE_SENS, tSlideSens, new String[][]{
                {"a", "ABSOLUTE"}, {"b", "HIGH"}, {"c", "NORMAL"}, {"d", "LESS"}, {"e", "NO_SLIDE"}});

        // Lafuk.c (PRIME) & Lafuk.n (name:String)
        {
            ClassDef kt = tKbType == null ? null : classes.get(tKbType);
            recordField(C_KB_TYPE, "n", "Ljava/lang/String;",
                    kt == null ? Collections.emptyList() : fieldNames(fieldsOfType(kt, false, "Ljava/lang/String;")),
                    true, "unique String field on KeyboardType");
            List<String> primeCands = new ArrayList<>();
            if (kt != null) {
                Method clinit = findMethodByRef(kt, "<clinit>", "()V");
                if (clinit != null) {
                    List<InsnInfo> insns = getInsns(clinit);
                    for (int i = 0; i < insns.size(); i++) {
                        InsnInfo ii = insns.get(i);
                        if (ii.op.startsWith("const-string") && ii.ins instanceof ReferenceInstruction
                                && "prime".equals(String.valueOf(((ReferenceInstruction) ii.ins).getReference()))) {
                            for (int j = i + 1; j < Math.min(insns.size(), i + 8); j++) {
                                InsnInfo nj = insns.get(j);
                                if ("sput-object".equals(nj.op) && nj.ins instanceof ReferenceInstruction) {
                                    FieldReference fr = (FieldReference) ((ReferenceInstruction) nj.ins).getReference();
                                    if (tKbType.equals(fr.getDefiningClass()) && tKbType.equals(fr.getType())) {
                                        primeCands.add(fr.getName());
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            recordField(C_KB_TYPE, "c", C_KB_TYPE, primeCands, true, "static KeyboardType \"prime\"");
        }

        // Lafuo.d (DEFAULT? check clinit!) & Lafuu.b (BODY)
        {
            ClassDef vt = tViewTypeEnum == null ? null : classes.get(tViewTypeEnum);
            Map<String, String> vtMap = parseEnumConstants(vt);
            String body = vtMap.get("BODY");
            recordField(C_VIEW_TYPE_ENUM, "b", C_VIEW_TYPE_ENUM,
                    body == null ? Collections.emptyList() : Collections.singletonList(body), true, "enum constant BODY");

            ClassDef dir = tDirEnum == null ? null : classes.get(tDirEnum);
            Map<String, String> dirMap = parseEnumConstants(dir);
            String dirD = dirMap.get("LOCALE");
            if (dirD == null) dirD = dirMap.get("DEFAULT");
            if (dirD == null && dirMap.size() == 4) {
                // Fallback: 4th enum constant (ordinal 3) used in GboardBridge.cloneBodyViewDef
                int idx = 0;
                for (String v : dirMap.values()) { if (idx++ == 3) dirD = v; }
            }
            recordField(C_DIR_ENUM, "d", C_DIR_ENUM,
                    dirD == null ? Collections.emptyList() : Collections.singletonList(dirD), true,
                    "4th Direction enum constant (" + dirMap.keySet() + ")");
        }

        // --- ActionDef$Builder (Lafqf;) ---
        {
            ClassDef ab = tActionBuilder == null ? null : classes.get(tActionBuilder);
            recordField(C_ACTION_BUILDER, "b", C_ACTION_TYPE,
                    (ab == null || tActionType == null) ? Collections.emptyList() : fieldNames(fieldsOfType(ab, false, tActionType)),
                    true, "unique ActionType field");
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            if (ab != null && tActionType != null && tImmList != null) {
                String adSig = "(" + tActionType + tImmList + "ZZIZZZIILjava/lang/String;" + tImmList + "[IZ)V";
                // 18.6.3: ActionDef.<init>(ActionDef$Builder) reads builder fields -> calls ActionDef.<init>(14 params)
                // 18.8.4: ActionDef$Builder.b() reads builder fields -> calls ActionDef.<init>(14 params)
                ClassDef ad = classes.get(C_ACTION_DEF);
                if (ad != null) {
                    Method adWrapCtor = findMethodByRef(ad, "<init>", "(" + tActionBuilder + ")V");
                    if (adWrapCtor != null) {
                        p2f = traceBuilderFieldsPassedToCtor(adWrapCtor, tActionBuilder, C_ACTION_DEF, adSig);
                    }
                }
                if (p2f.isEmpty()) {
                    for (Method m : methodsWithSig(ab, false, "()" + C_ACTION_DEF)) {
                        p2f = traceBuilderFieldsPassedToCtor(m, tActionBuilder, C_ACTION_DEF, adSig);
                        if (!p2f.isEmpty()) break;
                    }
                }
            }
            recordFieldRef(C_ACTION_BUILDER, "f", "Z", p2f.get(2), true, "ActionDef.<init> param 2");
            recordFieldRef(C_ACTION_BUILDER, "g", "Z", p2f.get(3), true, "ActionDef.<init> param 3");
            recordFieldRef(C_ACTION_BUILDER, "h", "I", p2f.get(4), true, "ActionDef.<init> param 4");
            recordFieldRef(C_ACTION_BUILDER, "p", "Z", p2f.get(13), true, "ActionDef.<init> param 13");
        }

        // --- ImeDef$Builder (Lafrf;) ---
        {
            ClassDef ib = tImeBuilder == null ? null : classes.get(tImeBuilder);
            Set<String> attrs = new HashSet<>(Arrays.asList(
                    "inline_composing", "announce_auto_selected_candidate",
                    "always_show_suggestions", "supports_inline_suggestion"));
            Map<String, FieldReference> af = ib == null ? Collections.emptyMap() : parseXmlAttrFields(ib, attrs);
            recordFieldRef(C_IME_BUILDER, "h", "Z", af.get("inline_composing"), true, "XML attr inline_composing");
            recordFieldRef(C_IME_BUILDER, "j", "Z", af.get("announce_auto_selected_candidate"), true, "XML attr announce_auto_selected_candidate");
            recordFieldRef(C_IME_BUILDER, "r", "Z", af.get("always_show_suggestions"), true, "XML attr always_show_suggestions");
            recordFieldRef(C_IME_BUILDER, "y", "Z", af.get("supports_inline_suggestion"), true, "XML attr supports_inline_suggestion");
        }

        // --- KeyData (Lafru;) ---
        {
            ClassDef kd = tKeyData == null ? null : classes.get(tKeyData);
            recordField(C_KEY_DATA, "e", C_INTENTION,
                    (kd == null || tIntention == null) ? Collections.emptyList() : fieldNames(fieldsOfType(kd, false, tIntention)),
                    true, "unique Intention field");
            recordField(C_KEY_DATA, "f", "Ljava/lang/Object;",
                    kd == null ? Collections.emptyList() : fieldNames(fieldsOfType(kd, false, "Ljava/lang/Object;")),
                    true, "unique Object field");
            List<String> codeCands = new ArrayList<>();
            if (kd != null && tIntention != null) {
                Method ctor = findMethodByRef(kd, "<init>", "(I" + tIntention + "Ljava/lang/Object;I)V");
                if (ctor != null) {
                    FieldReference fr = parseCtorParamToField(kd, ctor).get(0);
                    if (fr != null) codeCands.add(fr.getName());
                }
            }
            mKeyDataField = recordField(C_KEY_DATA, "d", "I", codeCands, true, "KeyData.<init> param 0 (keyCode)");
        }

        // --- KeyboardDef$Builder (Lafsw;) ---
        {
            ClassDef kb = tKbBuilder == null ? null : classes.get(tKbBuilder);
            recordField(C_KB_BUILDER, "v", C_XML_VAR_CTX,
                    (kb == null || tXmlVarCtx == null) ? Collections.emptyList() : fieldNames(fieldsOfType(kb, false, tXmlVarCtx)),
                    true, "unique XmlVarContext field");
        }

        // --- SoftKeyDef$Builder (Lafvo;) ---
        {
            ClassDef sb = tSkBuilder == null ? null : classes.get(tSkBuilder);
            Set<String> attrs = new HashSet<>(Arrays.asList(
                    "multi_touch", "disable_lift_to_tap", "alpha", "tooltip_text", "layout"));
            Map<String, FieldReference> af = sb == null ? Collections.emptyMap() : parseXmlAttrFields(sb, attrs);

            // Fallback/primary for a (id:I) & h (layout:I) via SoftKeyDef.<init> call in builder's b()
            FieldReference idField = null;
            FieldReference layoutField = af.get("layout");
            if (sb != null && tImmList != null) {
                if (hasSkCompose) {
                    String sig10 = "(" + C_SK_COMPOSE + "II" + tImmList + tImmList + "[I" + tImmList + "[ILjava/lang/String;Ljava/lang/String;)V";
                    for (Method m : methodsWithSig(sb, false, "()" + C_SK_DEF)) {
                        Map<Integer, FieldReference> pf = traceBuilderFieldsPassedToCtor(m, tSkBuilder, C_SK_DEF, sig10);
                        if (idField == null) idField = pf.get(1);
                        if (layoutField == null) layoutField = pf.get(2);
                    }
                } else {
                    String sig20 = "(II" + tImmList + tImmList + "[I" + tImmList + "[ILjava/lang/String;Ljava/lang/String;"
                            + tSlideSens + tPopupTiming + "IIIZZZFII)V";
                    for (Method m : methodsWithSig(sb, false, "()" + C_SK_DEF)) {
                        Map<Integer, FieldReference> pf = traceBuilderFieldsPassedToCtor(m, tSkBuilder, C_SK_DEF, sig20);
                        if (idField == null) idField = pf.get(0);
                        if (layoutField == null) layoutField = pf.get(1);
                    }
                }
            }
            recordFieldRef(C_SK_BUILDER, "a", "I", idField, true, "SoftKeyDef.<init> id param");
            recordFieldRef(C_SK_BUILDER, "h", "I", layoutField, true, "XML attr layout / SoftKeyDef.<init> layout param");
            recordFieldRef(C_SK_BUILDER, "j", "Z", af.get("multi_touch"), true, "XML attr multi_touch");
            recordField(C_SK_BUILDER, "k", C_POPUP_TIMING,
                    (sb == null || tPopupTiming == null) ? Collections.emptyList() : fieldNames(fieldsOfType(sb, false, tPopupTiming)),
                    true, "unique PopupTiming field");
            recordField(C_SK_BUILDER, "l", C_SLIDE_SENS,
                    (sb == null || tSlideSens == null) ? Collections.emptyList() : fieldNames(fieldsOfType(sb, false, tSlideSens)),
                    true, "unique SlideSensitivity field");
            recordField(C_SK_BUILDER, "m", "F",
                    sb == null ? Collections.emptyList() : fieldNames(fieldsOfType(sb, false, "F")),
                    true, "unique float span field");
            recordFieldRef(C_SK_BUILDER, "p", "I", af.get("alpha"), true, "XML attr alpha");
            recordFieldRef(C_SK_BUILDER, "r", "Z", af.get("disable_lift_to_tap"), true, "XML attr disable_lift_to_tap");
            recordFieldRef(C_SK_BUILDER, "u", "Ljava/lang/String;", af.get("tooltip_text"), true, "XML attr tooltip_text");
        }

        // --- StateMapping (Lafwj;) ---
        {
            ClassDef sm = tStateMapping == null ? null : classes.get(tStateMapping);
            recordField(C_STATE_MAPPING, "c", "[J",
                    sm == null ? Collections.emptyList() : fieldNames(fieldsOfType(sm, false, "[J")),
                    true, "unique long[] states field");
        }

        // --- LanguageTag (Lajru;) ---
        {
            ClassDef lt = tLangTag == null ? null : classes.get(tLangTag);
            List<String> gCands = new ArrayList<>();
            List<String> nCands = new ArrayList<>();
            if (lt != null) {
                for (Method m : allMethods(lt)) {
                    if (!"<init>".equals(m.getName())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() == 2 && "Ljava/lang/String;".equals(ps.get(1))) {
                        FieldReference nRef = parseCtorParamToField(lt, m).get(1);
                        if (nRef != null) nCands.add(nRef.getName());
                    } else if (ps.isEmpty()) {
                        // In <init>()V, first String field set to null is g (language); the one set to "" is n.
                        for (InsnInfo ii : getInsns(m)) {
                            if ("iput-object".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                                FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                                if (tLangTag.equals(fr.getDefiningClass()) && "Ljava/lang/String;".equals(fr.getType())) {
                                    gCands.add(fr.getName());
                                    break;
                                }
                            }
                        }
                    }
                }
            }
            recordField(C_LANG_TAG, "g", "Ljava/lang/String;", gCands, true, "first String field (language) in LanguageTag.<init>()");
            recordField(C_LANG_TAG, "n", "Ljava/lang/String;", nCands, true, "String param 1 (tag) in LanguageTag.<init>(Builder,String)");
        }

        // --- AbstractKeyboard ---
        {
            ClassDef ak = classes.get(C_ABSTRACT_KB);
            recordField(C_ABSTRACT_KB, "z", "Landroid/content/Context;",
                    ak == null ? Collections.emptyList() : fieldNames(fieldsOfType(ak, false, "Landroid/content/Context;")),
                    true, "unique Context field");
            recordField(C_ABSTRACT_KB, "A", C_KB_DELEGATE,
                    (ak == null || tKbDelegate == null) ? Collections.emptyList() : fieldNames(fieldsOfType(ak, false, tKbDelegate)),
                    true, "unique KeyboardDelegate field");
            recordField(C_ABSTRACT_KB, "B", C_KB_DEF,
                    ak == null ? Collections.emptyList() : fieldNames(fieldsOfType(ak, false, C_KB_DEF)),
                    true, "unique KeyboardDef field");
        }

        // --- Keyboard.F:J ---
        {
            ClassDef kb = classes.get(C_KEYBOARD);
            List<String> fCands = new ArrayList<>();
            if (kb != null) {
                for (Method m : methodsWithSig(kb, false, "(J)V")) {
                    if (!methodContainsString(m, "Keyboard.setStates")) continue;
                    // First iget-wide before cmp-long/iput-wide is the current states field (F).
                    for (InsnInfo ii : getInsns(m)) {
                        if ("iget-wide".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                            FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (C_KEYBOARD.equals(fr.getDefiningClass())) {
                                fCands.add(fr.getName());
                                break;
                            }
                        }
                    }
                }
            }
            recordField(C_KEYBOARD, "F", "J", fCands, true, "current states field read first in Keyboard.setStates(J)");
        }

        // --- ActionDef ---
        {
            ClassDef ad = classes.get(C_ACTION_DEF);
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            if (ad != null && tActionType != null && tImmList != null) {
                String sig = "(" + tActionType + tImmList + "ZZIZZZIILjava/lang/String;" + tImmList + "[IZ)V";
                Method ctor = findMethodByRef(ad, "<init>", sig);
                if (ctor != null) p2f = parseCtorParamToField(ad, ctor);
            }
            recordFieldRef(C_ACTION_DEF, "f", C_ACTION_TYPE, p2f.get(0), true, "ActionDef.<init> param 0");
            recordFieldRef(C_ACTION_DEF, "g", C_IMM_LIST, p2f.get(1), true, "ActionDef.<init> param 1");
            recordFieldRef(C_ACTION_DEF, "h", "Z", p2f.get(2), true, "ActionDef.<init> param 2");
            recordFieldRef(C_ACTION_DEF, "i", "Z", p2f.get(3), true, "ActionDef.<init> param 3");
            recordFieldRef(C_ACTION_DEF, "j", "I", p2f.get(4), true, "ActionDef.<init> param 4");
            recordFieldRef(C_ACTION_DEF, "q", C_IMM_LIST, p2f.get(11), true, "ActionDef.<init> param 11");
        }

        // --- ImeDef ---
        {
            ClassDef id = classes.get(C_IME_DEF);
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            if (id != null) {
                for (Method m : allMethods(id)) {
                    if (!"<init>".equals(m.getName())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() >= 15 && C_KB_GROUP_DEF.equals(ps.get(5))) {
                        p2f = parseCtorParamToField(id, m);
                        break;
                    }
                }
            }
            recordFieldRef(C_IME_DEF, "d", "Ljava/lang/String;", p2f.get(0), true, "ImeDef.<init> stringId");
            recordFieldRef(C_IME_DEF, "e", "Ljava/lang/String;", p2f.get(1), true, "ImeDef.<init> className");
            recordFieldRef(C_IME_DEF, "f", "Ljava/lang/String;", p2f.get(2), true, "ImeDef.<init> language");
            recordFieldRef(C_IME_DEF, "g", C_LANG_TAG, p2f.get(3), true, "ImeDef.<init> languageTag");
            recordFieldRef(C_IME_DEF, "i", C_KB_GROUP_DEF, p2f.get(5), true, "ImeDef.<init> keyboardGroupDef");
            recordFieldRef(C_IME_DEF, "r", C_EXTRA_VALUES, p2f.get(14), true, "ImeDef.<init> extraValues");
        }

        // --- ImeListDef ---
        {
            ClassDef ild = classes.get(C_IME_LIST_DEF);
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            if (ild != null) {
                for (Method m : allMethods(ild)) {
                    if (!"<init>".equals(m.getName())) continue;
                    List<String> ps = paramTypes(m);
                    if (ps.size() == 8 && "Ljava/util/Map;".equals(ps.get(0)) && "Ljava/util/Map;".equals(ps.get(1))) {
                        p2f = parseCtorParamToField(ild, m);
                        break;
                    }
                }
            }
            recordFieldRef(C_IME_LIST_DEF, "c", "Ljava/util/Map;", p2f.get(1), true, "ImeListDef.<init> languageAliases");
        }

        // --- KeyMappingDef ---
        {
            ClassDef kmd = classes.get(C_KEY_MAPPING_DEF);
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            List<String> eCands = new ArrayList<>();
            if (kmd != null) {
                Method ctor = findMethodByRef(kmd, "<init>", "(Landroid/util/SparseArray;Landroid/util/SparseArray;)V");
                if (ctor != null) p2f = parseCtorParamToField(kmd, ctor);
                eCands.addAll(fieldNames(fieldsOfType(kmd, false, "J")));
            }
            recordFieldRef(C_KEY_MAPPING_DEF, "c", "Landroid/util/SparseArray;", p2f.get(0), true, "KeyMappingDef.<init> param 0");
            recordFieldRef(C_KEY_MAPPING_DEF, "d", "Landroid/util/SparseArray;", p2f.get(1), true, "KeyMappingDef.<init> param 1");
            recordField(C_KEY_MAPPING_DEF, "e", "J", eCands, true, "unique long statesMask field");
        }

        // --- KeyboardDef ---
        {
            ClassDef kd = classes.get(C_KB_DEF);
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            if (kd != null && tRecentKeyEnum != null && tKbType != null && tImmMap != null) {
                String sig = "(Ljava/util/List;Ljava/lang/String;IJFJLjava/lang/String;J"
                        + tRecentKeyEnum + tKbType + "II[" + C_KB_VIEW_DEF + "[IJJ" + tImmMap + tImmMap + ")V";
                Method ctor = findMethodByRef(kd, "<init>", sig);
                if (ctor != null) p2f = parseCtorParamToField(kd, ctor);
            }
            recordFieldRef(C_KB_DEF, "e", "Ljava/util/List;", p2f.get(0), true, "KeyboardDef.<init> param 0");
            recordFieldRef(C_KB_DEF, "f", "Ljava/lang/String;", p2f.get(1), true, "KeyboardDef.<init> param 1");
            recordFieldRef(C_KB_DEF, "g", "I", p2f.get(2), true, "KeyboardDef.<init> param 2");
            recordFieldRef(C_KB_DEF, "h", "J", p2f.get(3), true, "KeyboardDef.<init> param 3");
            recordFieldRef(C_KB_DEF, "i", "F", p2f.get(4), true, "KeyboardDef.<init> param 4");
            recordFieldRef(C_KB_DEF, "j", "J", p2f.get(5), true, "KeyboardDef.<init> param 5");
            recordFieldRef(C_KB_DEF, "k", "Ljava/lang/String;", p2f.get(6), true, "KeyboardDef.<init> param 6");
            recordFieldRef(C_KB_DEF, "l", "J", p2f.get(7), true, "KeyboardDef.<init> param 7");
            recordFieldRef(C_KB_DEF, "m", C_RECENT_KEY_ENUM, p2f.get(8), true, "KeyboardDef.<init> param 8");
            recordFieldRef(C_KB_DEF, "n", C_KB_TYPE, p2f.get(9), true, "KeyboardDef.<init> param 9");
            recordFieldRef(C_KB_DEF, "o", "I", p2f.get(10), true, "KeyboardDef.<init> param 10");
            recordFieldRef(C_KB_DEF, "p", "I", p2f.get(11), true, "KeyboardDef.<init> param 11");
            recordFieldRef(C_KB_DEF, "q", "[" + C_KB_VIEW_DEF, p2f.get(12), true, "KeyboardDef.<init> param 12");
            recordFieldRef(C_KB_DEF, "r", "[I", p2f.get(13), true, "KeyboardDef.<init> param 13");
            recordFieldRef(C_KB_DEF, "s", "J", p2f.get(14), true, "KeyboardDef.<init> param 14");
            recordFieldRef(C_KB_DEF, "t", "J", p2f.get(15), true, "KeyboardDef.<init> param 15");
            recordFieldRef(C_KB_DEF, "u", C_IMM_MAP, p2f.get(16), true, "KeyboardDef.<init> param 16");
            recordFieldRef(C_KB_DEF, "v", C_IMM_MAP, p2f.get(17), true, "KeyboardDef.<init> param 17");
        }

        // --- KeyboardDefInfo ---
        {
            ClassDef kdi = classes.get(C_KB_DEF_INFO);
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            if (kdi != null && tKbType != null && tExtraValues != null) {
                Method ctor = findMethodByRef(kdi, "<init>", "(" + tKbType + "JLjava/util/List;" + tExtraValues + ")V");
                if (ctor != null) p2f = parseCtorParamToField(kdi, ctor);
            }
            recordFieldRef(C_KB_DEF_INFO, "c", "J", p2f.get(1), true, "KeyboardDefInfo.<init> param 1");
            recordFieldRef(C_KB_DEF_INFO, "d", "Ljava/util/List;", p2f.get(2), true, "KeyboardDefInfo.<init> param 2");
            recordFieldRef(C_KB_DEF_INFO, "e", C_EXTRA_VALUES, p2f.get(3), true, "KeyboardDefInfo.<init> param 3");
        }

        // --- KeyboardGroupDef ---
        {
            ClassDef kgd = classes.get(C_KB_GROUP_DEF);
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            if (kgd != null && tImmMap != null) {
                String sig = "(Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;[IIIZZZ"
                        + tImmMap + C_OVERRIDE_XML + ")V";
                Method ctor = findMethodByRef(kgd, "<init>", sig);
                if (ctor != null) p2f = parseCtorParamToField(kgd, ctor);
            }
            recordFieldRef(C_KB_GROUP_DEF, "d", "Ljava/lang/String;", p2f.get(0), true, "KeyboardGroupDef.<init> param 0");
            recordFieldRef(C_KB_GROUP_DEF, "f", "Ljava/lang/String;", p2f.get(2), true, "KeyboardGroupDef.<init> param 2");
            recordFieldRef(C_KB_GROUP_DEF, "g", "Ljava/lang/String;", p2f.get(3), true, "KeyboardGroupDef.<init> param 3");
            recordFieldRef(C_KB_GROUP_DEF, "h", "Ljava/lang/String;", p2f.get(4), true, "KeyboardGroupDef.<init> param 4");
            recordFieldRef(C_KB_GROUP_DEF, "i", "[I", p2f.get(5), true, "KeyboardGroupDef.<init> param 5");
            recordFieldRef(C_KB_GROUP_DEF, "j", "I", p2f.get(6), true, "KeyboardGroupDef.<init> param 6");
            recordFieldRef(C_KB_GROUP_DEF, "k", "I", p2f.get(7), true, "KeyboardGroupDef.<init> param 7");
            recordFieldRef(C_KB_GROUP_DEF, "l", "Z", p2f.get(8), true, "KeyboardGroupDef.<init> param 8");
            recordFieldRef(C_KB_GROUP_DEF, "m", "Z", p2f.get(9), true, "KeyboardGroupDef.<init> param 9");
            recordFieldRef(C_KB_GROUP_DEF, "n", "Z", p2f.get(10), true, "KeyboardGroupDef.<init> param 10");
            recordFieldRef(C_KB_GROUP_DEF, "o", C_IMM_MAP, p2f.get(11), true, "KeyboardGroupDef.<init> param 11");
            recordFieldRef(C_KB_GROUP_DEF, "p", C_OVERRIDE_XML, p2f.get(12), true, "KeyboardGroupDef.<init> param 12");
        }

        // --- KeyboardSource$Xml ---
        {
            ClassDef xs = classes.get(C_KB_SRC_XML);
            recordField(C_KB_SRC_XML, "a", "I",
                    xs == null ? Collections.emptyList() : fieldNames(fieldsOfType(xs, false, "I")),
                    true, "unique int field on KeyboardSource$Xml");
        }

        // --- KeyboardViewDef & MotionEventHandlerInfo ---
        {
            ClassDef kvd = classes.get(C_KB_VIEW_DEF);
            Map<Integer, FieldReference> p2f = Collections.emptyMap();
            if (kvd != null && tViewTypeEnum != null && tDirEnum != null) {
                String sig = "(I" + tViewTypeEnum + "ZIZZ" + tDirEnum + C_KEY_MAPPING_DEF + "[" + C_KB_VIEW_HANDLER + ")V";
                Method ctor = findMethodByRef(kvd, "<init>", sig);
                if (ctor != null) p2f = parseCtorParamToField(kvd, ctor);
            }
            recordFieldRef(C_KB_VIEW_DEF, "b", "I", p2f.get(0), true, "KeyboardViewDef.<init> param 0");
            recordFieldRef(C_KB_VIEW_DEF, "c", C_VIEW_TYPE_ENUM, p2f.get(1), true, "KeyboardViewDef.<init> param 1");
            recordFieldRef(C_KB_VIEW_DEF, "d", "Z", p2f.get(2), true, "KeyboardViewDef.<init> param 2");
            recordFieldRef(C_KB_VIEW_DEF, "e", "I", p2f.get(3), true, "KeyboardViewDef.<init> param 3");
            recordFieldRef(C_KB_VIEW_DEF, "f", "Z", p2f.get(4), true, "KeyboardViewDef.<init> param 4");
            recordFieldRef(C_KB_VIEW_DEF, "g", "Z", p2f.get(5), true, "KeyboardViewDef.<init> param 5");
            recordFieldRef(C_KB_VIEW_DEF, "h", C_DIR_ENUM, p2f.get(6), true, "KeyboardViewDef.<init> param 6");
            recordFieldRef(C_KB_VIEW_DEF, "i", C_KEY_MAPPING_DEF, p2f.get(7), true, "KeyboardViewDef.<init> param 7");
            recordFieldRef(C_KB_VIEW_DEF, "j", "[" + C_KB_VIEW_HANDLER, p2f.get(8), true, "KeyboardViewDef.<init> param 8");

            ClassDef mh = classes.get(C_KB_VIEW_HANDLER);
            Map<Integer, FieldReference> mhPf = Collections.emptyMap();
            if (mh != null) {
                Method ctor = findMethodByRef(mh, "<init>", "(Ljava/lang/String;Ljava/lang/String;Z)V");
                if (ctor != null) mhPf = parseCtorParamToField(mh, ctor);
            }
            recordFieldRef(C_KB_VIEW_HANDLER, "b", "Ljava/lang/String;", mhPf.get(0), true, "MotionEventHandlerInfo.<init> param 0");
            recordFieldRef(C_KB_VIEW_HANDLER, "c", "Ljava/lang/String;", mhPf.get(1), true, "MotionEventHandlerInfo.<init> param 1");
            recordFieldRef(C_KB_VIEW_HANDLER, "d", "Z", mhPf.get(2), true, "MotionEventHandlerInfo.<init> param 2");
        }

        // --- SoftKeyDef & SoftKeyDef$Compose ---
        {
            ClassDef skd = classes.get(C_SK_DEF);
            if (hasSkCompose) {
                ClassDef skc = classes.get(C_SK_COMPOSE);
                Map<Integer, FieldReference> p2f = Collections.emptyMap();
                if (skd != null && tImmList != null) {
                    String sig10 = "(" + C_SK_COMPOSE + "II" + tImmList + tImmList + "[I" + tImmList + "[ILjava/lang/String;Ljava/lang/String;)V";
                    Method ctor = findMethodByRef(skd, "<init>", sig10);
                    if (ctor != null) p2f = parseCtorParamToField(skd, ctor);
                }
                recordFieldRef(C_SK_DEF, "f", C_SK_COMPOSE, p2f.get(0), false, "SoftKeyDef.<init> compose");
                recordFieldRef(C_SK_DEF, "g", "I", p2f.get(1), true, "SoftKeyDef.<init> id");
                recordFieldRef(C_SK_DEF, "h", "I", p2f.get(2), true, "SoftKeyDef.<init> layoutId");
                recordFieldRef(C_SK_DEF, "i", C_IMM_LIST, p2f.get(3), true, "SoftKeyDef.<init> actionDefs");
                recordFieldRef(C_SK_DEF, "j", C_IMM_LIST, p2f.get(4), true, "SoftKeyDef.<init> labels");
                recordFieldRef(C_SK_DEF, "k", "[I", p2f.get(5), true, "SoftKeyDef.<init> labelLocations");
                recordFieldRef(C_SK_DEF, "l", C_IMM_LIST, p2f.get(6), true, "SoftKeyDef.<init> icons");
                recordFieldRef(C_SK_DEF, "m", "[I", p2f.get(7), true, "SoftKeyDef.<init> iconLocations");

                Map<Integer, FieldReference> cp2f = Collections.emptyMap();
                if (skc != null && tSlideSens != null && tPopupTiming != null) {
                    String csig = "(" + tSlideSens + tPopupTiming + "IIIZZZFII)V";
                    Method ctor = findMethodByRef(skc, "<init>", csig);
                    if (ctor != null) cp2f = parseCtorParamToField(skc, ctor);
                }
                recordFieldRef(C_SK_COMPOSE, "b", C_SLIDE_SENS, cp2f.get(0), false, "SoftKeyDef$Compose.<init> slideSensitivity");
                recordFieldRef(C_SK_COMPOSE, "c", C_POPUP_TIMING, cp2f.get(1), false, "SoftKeyDef$Compose.<init> popupTiming");
                recordFieldRef(C_SK_COMPOSE, "g", "Z", cp2f.get(5), false, "SoftKeyDef$Compose.<init> multiTouch");
                recordFieldRef(C_SK_COMPOSE, "i", "Z", cp2f.get(7), false, "SoftKeyDef$Compose.<init> disableLiftToTap");
                recordFieldRef(C_SK_COMPOSE, "j", "F", cp2f.get(8), false, "SoftKeyDef$Compose.<init> span");
            } else {
                // 18.8.4+ flattened SoftKeyDef
                Map<Integer, FieldReference> p2f = Collections.emptyMap();
                if (skd != null && tImmList != null && tSlideSens != null && tPopupTiming != null) {
                    String sig20 = "(II" + tImmList + tImmList + "[I" + tImmList + "[ILjava/lang/String;Ljava/lang/String;"
                            + tSlideSens + tPopupTiming + "IIIZZZFII)V";
                    Method ctor = findMethodByRef(skd, "<init>", sig20);
                    if (ctor != null) p2f = parseCtorParamToField(skd, ctor);
                }
                addReport("F:" + C_SK_DEF + "->f:" + C_SK_COMPOSE, STATUS_WARN,
                        "SoftKeyDef$Compose flattened into SoftKeyDef", false, null);
                recordFieldRef(C_SK_DEF, "g", "I", p2f.get(0), true, "flattened SoftKeyDef.<init> id");
                recordFieldRef(C_SK_DEF, "h", "I", p2f.get(1), true, "flattened SoftKeyDef.<init> layoutId");
                recordFieldRef(C_SK_DEF, "i", C_IMM_LIST, p2f.get(2), true, "flattened SoftKeyDef.<init> actionDefs");
                recordFieldRef(C_SK_DEF, "j", C_IMM_LIST, p2f.get(3), true, "flattened SoftKeyDef.<init> labels");
                recordFieldRef(C_SK_DEF, "k", "[I", p2f.get(4), true, "flattened SoftKeyDef.<init> labelLocations");
                recordFieldRef(C_SK_DEF, "l", C_IMM_LIST, p2f.get(5), true, "flattened SoftKeyDef.<init> icons");
                recordFieldRef(C_SK_DEF, "m", "[I", p2f.get(6), true, "flattened SoftKeyDef.<init> iconLocations");

                // Emit FF (flattened field) records for the 5 SoftKeyDef$Compose fields now living on SoftKeyDef
                String[][] flatCompose = {
                        {"b", C_SLIDE_SENS, "9"},
                        {"c", C_POPUP_TIMING, "10"},
                        {"g", "Z", "14"},
                        {"i", "Z", "16"},
                        {"j", "F", "17"},
                };
                for (String[] fc : flatCompose) {
                    FieldReference fr = p2f.get(Integer.parseInt(fc[2]));
                    String key = "FF:" + C_SK_DEF + "->f." + fc[0] + ":" + fc[1];
                    if (fr != null) {
                        String tsv = "FF\t" + C_SK_DEF + "\tf\t" + C_SK_COMPOSE + "\t"
                                + fc[0] + "\t" + fc[1] + "\t" + fr.getName();
                        addReport(key, STATUS_MATCHED,
                                C_SK_DEF + "->" + fr.getName() + ":" + fr.getType() + " (flattened from SoftKeyDef$Compose)",
                                true, tsv);
                    } else {
                        addReport(key, STATUS_MISSING,
                                "no match (flattened SoftKeyDef.<init> param " + fc[2] + ")",
                                true, null);
                    }
                }
            }
        }

        // --- SoftKeyView ---
        {
            ClassDef skv = classes.get(C_SKV);
            recordField(C_SKV, "c", C_SUPPLIER,
                    (skv == null || tSupplier == null) ? Collections.emptyList() : fieldNames(fieldsOfType(skv, false, tSupplier)),
                    true, "unique Supplier field");
        }

        // --- SoftKeyboardView ---
        {
            ClassDef skbv = classes.get(C_SKBV);
            recordField(C_SKBV, "H", C_SUPPLIER,
                    (skbv == null || tSupplier == null) ? Collections.emptyList() : fieldNames(fieldsOfType(skbv, false, tSupplier)),
                    true, "unique Supplier field");

            List<String> fCands = new ArrayList<>();
            List<String> eCands = new ArrayList<>();
            List<String> kCands = new ArrayList<>();
            if (skbv != null) {
                Method kMethod = findMethodByRef(skbv, "K", "(I" + C_SK_DEF + "J)V");
                // Structural match without hardcoding "K": (I, SoftKeyDef, J)->V on SoftKeyboardView
                if (kMethod == null) {
                    List<Method> ms = methodsWithSig(skbv, false, "(I" + C_SK_DEF + "J)V");
                    if (ms.size() == 1) kMethod = ms.get(0);
                }
                if (kMethod != null) {
                    List<InsnInfo> insns = getInsns(kMethod);
                    // Order in K(int, SoftKeyDef, long): iget F (SparseArray) -> SoftKeyView.s -> iget K ([Z) -> iget E (SparseArray)
                    List<String> saSeen = new ArrayList<>();
                    for (InsnInfo ii : insns) {
                        if ("iget-object".equals(ii.op) && ii.ins instanceof ReferenceInstruction) {
                            FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (!C_SKBV.equals(fr.getDefiningClass())) continue;
                            if ("Landroid/util/SparseArray;".equals(fr.getType()) && !saSeen.contains(fr.getName())) {
                                saSeen.add(fr.getName());
                            } else if ("[Z".equals(fr.getType())) {
                                kCands.add(fr.getName());
                            }
                        }
                    }
                    if (saSeen.size() == 2) {
                        fCands.add(saSeen.get(0));
                        eCands.add(saSeen.get(1));
                    }
                }
            }
            fSkbvKeysMap = recordField(C_SKBV, "F", "Landroid/util/SparseArray;", fCands, true, "SoftKeyView SparseArray in (I,SoftKeyDef,J)V");
            fSkbvGroupsMap = recordField(C_SKBV, "E", "Landroid/util/SparseArray;", eCands, true, "group SparseArray in (I,SoftKeyDef,J)V");
            recordField(C_SKBV, "K", "[Z", kCands, true, "dirty boolean[] for SoftKeyView SparseArray");

            // SoftKeyboardView.M:Z — boolean field passed to SoftKeyView's (Z)->V non-setEnabled setter (or 1st final Z field!)
            List<String> mCands = new ArrayList<>();
            ClassDef skv = classes.get(C_SKV);
            if (skv != null) {
                for (Method m : methodsWithSig(skv, false, "(Z)V")) {
                    if (!"setEnabled".equals(m.getName()) && !Modifier.isStatic(m.getAccessFlags())
                            && Modifier.isPublic(m.getAccessFlags()) && Modifier.isFinal(m.getAccessFlags())) {
                        // SoftKeyView.m(Z)V reads SoftKeyDef's second String field (contentDescription/etc.)
                        if (methodReadsOrWritesField(m, C_SK_DEF, null, "Ljava/lang/String;")) {
                            mSkvIsShiftedMethod = m.getName();
                        }
                    }
                }
            }
            if (skbv != null && mSkvIsShiftedMethod != null) {
                for (Method m : allMethods(skbv)) {
                    List<InsnInfo> insns = getInsns(m);
                    for (int i = 0; i < insns.size(); i++) {
                        InsnInfo ii = insns.get(i);
                        if (ii.op.startsWith("invoke-virtual") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (C_SKV.equals(mr.getDefiningClass()) && mSkvIsShiftedMethod.equals(mr.getName())
                                    && "(Z)V".equals(jvmSig(mr))) {
                                int[] regs = getInvokeRegs(ii.ins);
                                if (regs.length == 2) {
                                    for (int j = i - 1; j >= Math.max(0, i - 6); j--) {
                                        InsnInfo pj = insns.get(j);
                                        if ("iget-boolean".equals(pj.op) && pj.ins instanceof TwoRegisterInstruction
                                                && pj.ins instanceof ReferenceInstruction
                                                && ((TwoRegisterInstruction) pj.ins).getRegisterA() == regs[1]) {
                                            FieldReference fr = (FieldReference) ((ReferenceInstruction) pj.ins).getReference();
                                            if (C_SKBV.equals(fr.getDefiningClass())) mCands.add(fr.getName());
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (mCands.isEmpty() && skbv != null) {
                // Fallback: unique final Z field read in SoftKeyboardView and NOT setEnabled; check <init>
                for (Field f : instanceFields(skbv)) {
                    if ("Z".equals(f.getType()) && Modifier.isPublic(f.getAccessFlags()) && Modifier.isFinal(f.getAccessFlags())) {
                        // SoftKeyboardView has two public final Z fields: M (isShifted/etc.) and N
                        mCands.add(f.getName());
                    }
                }
                if (mCands.size() > 1 && mCands.contains("M")) {
                    // Only keep if read directly when inflating/attaching SoftKeyView — inspect via XML attr fallback below
                    mCands.clear();
                    for (Method m : allMethods(skbv)) {
                        if (!"<init>".equals(m.getName())) continue;
                        List<InsnInfo> insns = getInsns(m);
                        for (int i = 0; i < insns.size(); i++) {
                            InsnInfo ii = insns.get(i);
                            if (ii.op.startsWith("iput-boolean") && ii.ins instanceof ReferenceInstruction) {
                                FieldReference fr = (FieldReference) ((ReferenceInstruction) ii.ins).getReference();
                                if (C_SKBV.equals(fr.getDefiningClass()) && Modifier.isPublic(findField(skbv, fr.getName(), "Z").getAccessFlags())
                                        && Modifier.isFinal(findField(skbv, fr.getName(), "Z").getAccessFlags())) {
                                    mCands.add(fr.getName());
                                    break;
                                }
                            }
                        }
                        if (!mCands.isEmpty()) break;
                    }
                }
            }
            recordField(C_SKBV, "M", "Z", mCands, true, "public final boolean passed to SoftKeyView.m(Z)");
        }

        // --- DynamicKeyMappingManager (Ljlu;) ---
        if (tDynMgr != null && tSkBuilder != null && tActionBuilder != null && tKmBuilder != null) {
            ClassDef dm = classes.get(tDynMgr);
            recordField(C_DYN_MGR, "b", C_SK_BUILDER, fieldNames(fieldsOfType(dm, false, tSkBuilder)), false, "SoftKeyDef$Builder field");
            recordField(C_DYN_MGR, "c", C_ACTION_BUILDER, fieldNames(fieldsOfType(dm, false, tActionBuilder)), false, "ActionDef$Builder field");
            recordField(C_DYN_MGR, "d", C_KM_BUILDER, fieldNames(fieldsOfType(dm, false, tKmBuilder)), false, "KeyMappingDef$Builder field");
            recordField(C_DYN_MGR, "e", C_KEY_MAPPING_DEF, fieldNames(fieldsOfType(dm, false, C_KEY_MAPPING_DEF)), false, "KeyMappingDef field");
        }
    }

    private void recordEnumConstants(String oldDesc, String targetDesc, String[][] pairs) {
        ClassDef cd = targetDesc == null ? null : classes.get(targetDesc);
        Map<String, String> ec = parseEnumConstants(cd);
        for (String[] pair : pairs) {
            String target = ec.get(pair[1]);
            recordField(oldDesc, pair[0], oldDesc,
                    target == null ? Collections.emptyList() : Collections.singletonList(target),
                    true, "enum constant " + pair[1]);
        }
    }

    private static List<String> fieldNames(List<Field> fields) {
        List<String> out = new ArrayList<>(fields.size());
        for (Field f : fields) out.add(f.getName());
        return out;
    }

    // ==================== PHASE 3: METHODS ====================

    private void resolveMethods() {
        // --- Event (Lacjd;) ---
        recordMethodExact(C_EVENT, "g", "()" + C_KEY_DATA, tEvent, false,
                tKeyData == null ? "" : "()" + tKeyData, true, "unique ()->KeyData");

        // --- EnabledEntriesHolder (Laebw;) ---
        recordMethodExact(C_ENABLED_ENTRIES, "a", "()" + C_IMM_LIST, tEnabledEntries, true,
                tImmList == null ? "" : "()" + tImmList, true, "static ()->ImmutableList");

        // --- InputMethodEntry interface (Laeby;) ---
        recordMethodExact(C_ENTRY_IFACE, "i", "()" + C_LANG_TAG, tEntryIface, false,
                tLangTag == null ? "" : "()" + tLangTag, true, "EntryManager.T called ()->LanguageTag");
        // Disambiguate i() vs h() if both return LanguageTag, and n(I) vs o(I), and p() vs q()!
        resolveEntryIfaceMethods();

        // --- ImeDefCache (Laecp;) ---
        recordMethodExact(C_IME_DEF_CACHE, "a",
                "(Landroid/content/Context;" + C_IME_LIST_ITEM + C_XML_VAR_CTX + ")" + C_IMM_MAP,
                tImeDefCache, false,
                (tXmlVarCtx == null || tImmMap == null) ? "" : "(Landroid/content/Context;" + C_IME_LIST_ITEM + tXmlVarCtx + ")" + tImmMap,
                true, "loadImeDefs");

        // --- InputMethodEntryManager (Laefh;) ---
        recordMethodExact(C_ENTRY_MGR, "E", "(" + C_IME_DEF + C_LANG_TAG + C_XML_VAR_BUILDER + ")" + C_ENTRY_IMPL,
                tEntryMgr, false,
                (tLangTag == null || tXmlVarBuilder == null || tEntryImpl == null) ? ""
                        : "(" + C_IME_DEF + tLangTag + tXmlVarBuilder + ")" + tEntryImpl,
                true, "createEntry");
        recordMethodExact(C_ENTRY_MGR, "G", "(Landroid/content/Context;)" + C_ENTRY_MGR,
                tEntryMgr, true,
                tEntryMgr == null ? "" : "(Landroid/content/Context;)" + tEntryMgr,
                true, "static getInstance");
        recordMethodExact(C_ENTRY_MGR, "H", "(" + C_LANG_TAG + "Ljava/lang/String;)" + C_XML_VAR_BUILDER,
                tEntryMgr, false,
                (tLangTag == null || tXmlVarBuilder == null) ? ""
                        : "(" + tLangTag + "Ljava/lang/String;)" + tXmlVarBuilder,
                true, "createXmlVarBuilder");
        recordMethodExact(C_ENTRY_MGR, "T", "(" + C_IMM_LIST + "Z)V",
                tEntryMgr, false,
                tImmList == null ? "" : "(" + tImmList + "Z)V",
                true, "changeEnabledInputMethodEntries");
        {
            List<String> aiCands = new ArrayList<>();
            ClassDef em = tEntryMgr == null ? null : classes.get(tEntryMgr);
            if (em != null && mEntryMgrUseSysLangField != null) {
                for (Method m : methodsWithSig(em, false, "()V")) {
                    boolean clearsFlag = false;
                    boolean executesRunnable = false;
                    List<InsnInfo> insns = getInsns(m);
                    for (int i = 0; i < insns.size(); i++) {
                        InsnInfo ii = insns.get(i);
                        if ("if-eqz".equals(ii.op) && i > 0 && "iget-boolean".equals(insns.get(i - 1).op)) {
                            FieldReference fr = (FieldReference) ((ReferenceInstruction) insns.get(i - 1).ins).getReference();
                            if (mEntryMgrUseSysLangField.equals(fr.getName())) clearsFlag = true;
                        }
                        if (ii.op.startsWith("invoke-interface") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if ("Ljava/util/concurrent/Executor;".equals(mr.getDefiningClass()) && "execute".equals(mr.getName())) {
                                executesRunnable = true;
                            }
                        }
                    }
                    if (clearsFlag && executesRunnable) aiCands.add(m.getName());
                }
            }
            recordMethod(C_ENTRY_MGR, "ai", "()V", aiCands, true, "disables useSystemLanguage flag + Executor.execute");
        }

        // --- KeyboardDelegate (Laemr;) ---
        recordMethodExact(C_KB_DELEGATE, "B", "()" + C_ENTRY_IFACE, tKbDelegate, false,
                tEntryIface == null ? "" : "()" + tEntryIface, true, "unique ()->InputMethodEntry");

        // --- KeyboardViewHelper (Laeok;) ---
        recordMethodExact(C_KV_HELPER, "i", "(" + C_KEY_MAPPING_DEF + ")V", tKvHelper, false,
                "(" + C_KEY_MAPPING_DEF + ")V", true, "unique (KeyMappingDef)->V");

        // --- SoftKeyViewsMapper (Laepz;) ---
        {
            List<String> eCands = new ArrayList<>();
            List<String> fCands = new ArrayList<>();
            ClassDef vm = tViewsMapper == null ? null : classes.get(tViewsMapper);
            if (vm != null) {
                for (Method m : methodsWithSig(vm, false, "(J)V")) {
                    if (methodContainsString(m, "SoftKeyViewsMapper.updateGroupViews")) eCands.add(m.getName());
                    if (methodContainsString(m, "SoftKeyViewsMapper.updateSoftKeyViews")) fCands.add(m.getName());
                }
            }
            recordMethod(C_VIEWS_MAPPER, "e", "(J)V", eCands, true, "updateGroupViews");
            recordMethod(C_VIEWS_MAPPER, "f", "(J)V", fCands, true, "updateSoftKeyViews");
        }

        // --- ActionType enum ---
        recordMethodExact(C_ACTION_TYPE, "a", "(Ljava/lang/String;)" + C_ACTION_TYPE, tActionType, true,
                tActionType == null ? "" : "(Ljava/lang/String;)" + tActionType, true, "static valueOf");
        recordMethod(C_ACTION_TYPE, "name", "()Ljava/lang/String;", Collections.singletonList("name"), true, "Enum.name()");
        recordMethod(C_INTENTION, "name", "()Ljava/lang/String;", Collections.singletonList("name"), true, "Enum.name()");
        recordMethod(C_POPUP_TIMING, "name", "()Ljava/lang/String;", Collections.singletonList("name"), true, "Enum.name()");
        recordMethod(C_SLIDE_SENS, "name", "()Ljava/lang/String;", Collections.singletonList("name"), true, "Enum.name()");

        // --- ActionDef$Builder (Lafqf;) ---
        resolveActionBuilderMethods();

        // --- ExtraValues (Lafqy;) ---
        recordMethodExact(C_EXTRA_VALUES, "c", "(ILjava/lang/String;)Ljava/lang/CharSequence;",
                tExtraValues, false, "(ILjava/lang/String;)Ljava/lang/CharSequence;", true, "unique (I,String)->CharSequence");

        // --- ImeDef$Builder (Lafrf;) & factory (Lafrh;) ---
        recordMethodExact(C_IME_BUILDER, "b", "(Ljava/lang/String;)" + C_IME_DEF,
                tImeBuilder, false, "(Ljava/lang/String;)" + C_IME_DEF, true, "build(variant)");
        recordMethodExact(C_IME_BUILDER, "j", "(" + C_KB_GROUP_DEF + ")V",
                tImeBuilder, false, "(" + C_KB_GROUP_DEF + ")V", true, "setKeyboardGroupDef");
        recordMethodExact(C_IME_FACTORY, "a", "(" + C_IME_DEF + ")" + C_IME_BUILDER,
                tImeFactory, true, tImeBuilder == null ? "" : "(" + C_IME_DEF + ")" + tImeBuilder, true, "static from(ImeDef)");

        // --- KeyData (Lafru;) ---
        recordMethodCtor(C_KEY_DATA, "(I" + C_INTENTION + "Ljava/lang/Object;I)V",
                tKeyData, tIntention == null ? "" : "(I" + tIntention + "Ljava/lang/Object;I)V", "KeyData 4-arg ctor");

        // --- KeyCode helper (Lafrv;) ---
        recordMethodExact(C_KEY_CODE, "f", "(Ljava/lang/String;)I", tKeyCode, true, "(Ljava/lang/String;)I", true, "resolveKeyCode");
        recordMethodExact(C_KEY_CODE, "g", "(ILjava/lang/String;)Ljava/lang/String;", tKeyCode, true, "(ILjava/lang/String;)Ljava/lang/String;", true, "keyCodeName");

        // --- KeyMappingDef$Builder (Lafse;) ---
        recordMethodCtor(C_KM_BUILDER, "()V", tKmBuilder, "()V", "no-arg ctor");
        recordMethodExact(C_KM_BUILDER, "a", "()" + C_KEY_MAPPING_DEF, tKmBuilder, false, "()" + C_KEY_MAPPING_DEF, true, "build");
        recordMethodExact(C_KM_BUILDER, "e", "(I" + C_SK_DEF + "[J)V", tKmBuilder, false, "(I" + C_SK_DEF + "[J)V", true, "addMapping");
        {
            List<String> gCands = new ArrayList<>();
            ClassDef kb = tKmBuilder == null ? null : classes.get(tKmBuilder);
            if (kb != null) {
                for (Method m : methodsWithSig(kb, false, "()V")) {
                    if (Modifier.isPublic(m.getAccessFlags()) && (m.getAccessFlags() & 0x1000) == 0) {
                        // Reset method calls SparseArray.clear()
                        boolean clears = false;
                        for (InsnInfo ii : getInsns(m)) {
                            if (ii.op.startsWith("invoke-virtual") && ii.ins instanceof ReferenceInstruction) {
                                MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                                if ("Landroid/util/SparseArray;".equals(mr.getDefiningClass()) && "clear".equals(mr.getName())) {
                                    clears = true;
                                }
                            }
                        }
                        if (clears) gCands.add(m.getName());
                    }
                }
            }
            recordMethod(C_KM_BUILDER, "g", "()V", gCands, true, "reset clearing SparseArrays");
        }

        // --- KeyboardDef$Builder (Lafsw;) ---
        recordMethodCtor(C_KB_BUILDER, "()V", tKbBuilder, "()V", "no-arg ctor");
        recordMethodExact(C_KB_BUILDER, "b", "()" + C_KB_DEF, tKbBuilder, false, "()" + C_KB_DEF, true, "build");
        recordMethodExact(C_KB_BUILDER, "f", "(Landroid/content/Context;I)V", tKbBuilder, false, "(Landroid/content/Context;I)V", true, "loadFromXml");

        // --- KeyboardState helper (Lafuf;) & util (Lafui;) ---
        recordMethodExact(C_KB_STATE_HELPER, "b", "(Ljava/lang/String;)J", tKbStateHelper, true, "(Ljava/lang/String;)J", true, "parseState");
        recordMethodExact(C_KB_STATE_HELPER, "c", "(JLjava/lang/String;)Ljava/lang/String;", tKbStateHelper, true, "(JLjava/lang/String;)Ljava/lang/String;", true, "formatState");
        {
            List<String> bCands = new ArrayList<>();
            List<String> hCands = new ArrayList<>();
            ClassDef numMode = classes.get(C_NUM_MODE);
            if (numMode != null && tKbStateUtil != null) {
                for (Method m : methodsWithSig(numMode, false, "(JJ)I")) {
                    for (InsnInfo ii : getInsns(m)) {
                        if (ii.op.startsWith("invoke-static") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tKbStateUtil.equals(mr.getDefiningClass())) {
                                if ("(JJ)I".equals(jvmSig(mr))) bCands.add(mr.getName());
                                if ("(J)Z".equals(jvmSig(mr))) hCands.add(mr.getName());
                            }
                        }
                    }
                }
            }
            recordMethod(C_KB_STATE_UTIL, "b", "(JJ)I", bCands, true, "called from LatinKeyboardWithNumberMode (JJ)->I");
            recordMethod(C_KB_STATE_UTIL, "h", "(J)Z", hCands, true, "called from LatinKeyboardWithNumberMode (JJ)->I");
        }

        // --- SoftKeyDef$Builder (Lafvo;) ---
        resolveSoftKeyBuilderMethods();

        // --- StateMapping (Lafwj;) ---
        recordMethodExact(C_STATE_MAPPING, "b", "(J)Ljava/lang/Object;", tStateMapping, false, "(J)Ljava/lang/Object;", true, "unique (J)->Object");

        // --- LanguageTag (Lajru;) ---
        {
            List<String> gCands = new ArrayList<>();
            List<String> capGCands = new ArrayList<>();
            ClassDef em = tEntryMgr == null ? null : classes.get(tEntryMgr);
            if (em != null && tLangTag != null && tXmlVarBuilder != null) {
                String sig = "(" + tLangTag + "Ljava/lang/String;)" + tXmlVarBuilder;
                for (Method m : methodsWithSig(em, false, sig)) {
                    for (InsnInfo ii : getInsns(m)) {
                        if (ii.op.startsWith("invoke-virtual") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tLangTag.equals(mr.getDefiningClass()) && "()Z".equals(jvmSig(mr))) {
                                capGCands.add(mr.getName());
                            }
                        }
                    }
                }
            }
            ClassDef ei = tEntryImpl == null ? null : classes.get(tEntryImpl);
            if (ei != null && tLangTag != null) {
                Method clinit = findMethodByRef(ei, "<clinit>", "()V");
                if (clinit != null) {
                    for (InsnInfo ii : getInsns(clinit)) {
                        if (ii.op.startsWith("invoke-static") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tLangTag.equals(mr.getDefiningClass()) && "(Ljava/lang/String;)".equals(jvmSig(mr).substring(0, 20))
                                    && mr.getReturnType().equals(tLangTag)) {
                                gCands.add(mr.getName());
                            }
                        }
                    }
                }
            }
            recordMethod(C_LANG_TAG, "g", "(Ljava/lang/String;)" + C_LANG_TAG, gCands, true, "called with \"zz\" in EntryImpl.<clinit>");
            recordMethod(C_LANG_TAG, "G", "()Z", capGCands, true, "isRtl called in EntryManager \"rtl_layout\"");
        }

        // --- XmlVarBuilder & Conditions ---
        recordMethodCtor(C_LANG_COND, "(" + C_LANG_TAG + ")V", tLangCond, tLangTag == null ? "" : "(" + tLangTag + ")V", "ctor(LangTag)");
        recordMethodCtor(C_KV_COND, "(Ljava/lang/String;Ljava/lang/String;)V", tKvCond, "(Ljava/lang/String;Ljava/lang/String;)V", "ctor(String,String)");
        recordMethodCtor(C_XML_VAR_BUILDER, "(Landroid/content/Context;)V", tXmlVarBuilder, "(Landroid/content/Context;)V", "ctor(Context)");
        recordMethodExact(C_XML_VAR_BUILDER, "a", "()" + C_XML_VAR_CTX, tXmlVarBuilder, false,
                tXmlVarCtx == null ? "" : "()" + tXmlVarCtx, true, "build");
        recordMethodExact(C_XML_VAR_BUILDER, "c", "(" + C_XML_COND + ")V", tXmlVarBuilder, false,
                tXmlCond == null ? "" : "(" + tXmlCond + ")V", true, "addCondition");
        recordMethodExact(C_XML_VAR_BUILDER, "d", "(Ljava/lang/String;Z)V", tXmlVarBuilder, false,
                "(Ljava/lang/String;Z)V", true, "setBool");
        recordMethodExact(C_XML_VAR_BUILDER, "e", "(I)V", tXmlVarBuilder, false, "(I)V", true, "setKeyboardMode");
        recordMethodExact(C_XML_VAR_BUILDER, "f", "(Ljava/lang/String;)V", tXmlVarBuilder, false, "(Ljava/lang/String;)V", true, "setVariant");

        // --- ImmutableList (Lasrk;) & ImmutableMap (Lasru;) ---
        recordMethod(C_IMM_LIST, "get", "(I)Ljava/lang/Object;", Collections.singletonList("get"), true, "List.get");
        recordMethod(C_IMM_LIST, "isEmpty", "()Z", Collections.singletonList("isEmpty"), true, "List.isEmpty");
        recordMethod(C_IMM_LIST, "size", "()I", Collections.singletonList("size"), true, "List.size");
        recordMethod(C_IMM_LIST, "toArray", "([Ljava/lang/Object;)[Ljava/lang/Object;", Collections.singletonList("toArray"), true, "List.toArray");
        recordMethodExact(C_IMM_LIST, "o", "(Ljava/util/Collection;)" + C_IMM_LIST, tImmList, true,
                tImmList == null ? "" : "(Ljava/util/Collection;)" + tImmList, true, "static copyOf(Collection)");
        recordMethod(C_IMM_MAP, "get", "(Ljava/lang/Object;)Ljava/lang/Object;", Collections.singletonList("get"), true, "Map.get");
        recordMethodExact(C_IMM_MAP, "i", "(Ljava/util/Map;)" + C_IMM_MAP, tImmMap, true,
                tImmMap == null ? "" : "(Ljava/util/Map;)" + tImmMap, true, "static copyOf(Map)");

        // --- AccessibilityHelper.u()Z ---
        {
            List<String> uCands = new ArrayList<>();
            ClassDef lp = classes.get(C_LATIN_PRIME);
            if (lp != null && tA11yHelper != null) {
                for (Method m : methodsWithSig(lp, false, "()Ljava/lang/String;")) {
                    for (InsnInfo ii : getInsns(m)) {
                        if (ii.op.startsWith("invoke-interface") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tA11yHelper.equals(mr.getDefiningClass()) && "()Z".equals(jvmSig(mr))) {
                                uCands.add(mr.getName());
                            }
                        }
                    }
                }
            }
            recordMethod(C_A11Y_HELPER, "u", "()Z", uCands, true, "a11y check called in LatinPrimeKeyboard label ()->String");
        }

        // --- AbstractKeyboard & Keyboard ---
        recordMethodExact(C_ABSTRACT_KB, "cL", "()" + C_A11Y_HELPER, C_ABSTRACT_KB, false,
                tA11yHelper == null ? "" : "()" + tA11yHelper, true, "unique ()->A11yHelper");
        mKbGetHelper = recordMethodQuiet(C_KEYBOARD, false, tViewTypeEnum == null || tKvHelper == null ? "" : "(" + tViewTypeEnum + "Z)" + tKvHelper);
        recordMethodExact(C_KEYBOARD, "ak", "(" + C_VIEW_TYPE_ENUM + "Z)" + C_KV_HELPER, C_KEYBOARD, false,
                (tViewTypeEnum == null || tKvHelper == null) ? "" : "(" + tViewTypeEnum + "Z)" + tKvHelper, true, "getKeyboardViewHelper");
        {
            List<String> amCands = new ArrayList<>();
            ClassDef kb = classes.get(C_KEYBOARD);
            if (kb != null && tViewTypeEnum != null) {
                for (Method m : methodsWithSig(kb, false, "(" + tViewTypeEnum + "I)V")) {
                    if (Modifier.isFinal(m.getAccessFlags()) && getInsns(m).size() > 1) {
                        amCands.add(m.getName());
                    }
                }
            }
            recordMethod(C_KEYBOARD, "am", "(" + C_VIEW_TYPE_ENUM + "I)V", amCands, true, "final reloadViewDef");
        }
        {
            List<String> anCands = new ArrayList<>();
            ClassDef kb = classes.get(C_KEYBOARD);
            if (kb != null) {
                for (Method m : methodsWithSig(kb, false, "(J)V")) {
                    if (methodContainsString(m, "Keyboard.setStates")) anCands.add(m.getName());
                }
            }
            mKbSetStates = recordMethod(C_KEYBOARD, "an", "(J)V", anCands, true, "contains \"Keyboard.setStates\"");
        }
        recordMethodExact(C_KEYBOARD, "cC", "(JZ)V", C_KEYBOARD, false, "(JZ)V", true, "toggleKeyboardState");
        recordMethodExact(C_KEYBOARD, "cs", "(" + C_VIEW_TYPE_ENUM + ")I", C_KEYBOARD, false,
                tViewTypeEnum == null ? "" : "(" + tViewTypeEnum + ")I", true, "getDefaultViewId");
        {
            List<String> csCands = new ArrayList<>();
            ClassDef kb = classes.get(C_KEYBOARD);
            if (kb != null) {
                for (Method m : methodsWithSig(kb, false, "()Ljava/lang/String;")) {
                    if (methodCallsMethod(m, C_IME_DEF, null, "(Landroid/content/Context;)Ljava/lang/CharSequence;")) {
                        csCands.add(m.getName());
                    }
                }
            }
            mKbGetLabel = recordMethod(C_KEYBOARD, "cS", "()Ljava/lang/String;", csCands, true, "calls ImeDef.a(Context)");
        }

        // --- LatinPrimeKeyboard, JapanesePrimeKeyboard, LatinKeyboardWithNumberMode ---
        resolveKeyboardLifecycleMethods();

        // --- ActionDef, ImeListDef, Ctors ---
        recordMethodExact(C_ACTION_DEF, "c", "(I)Ljava/lang/String;", C_ACTION_DEF, false, "(I)Ljava/lang/String;", true, "getPopupLabel");
        recordMethodExact(C_IME_LIST_DEF, "c", "(" + C_LANG_TAG + ")" + C_IME_LIST_ITEM, C_IME_LIST_DEF, false,
                tLangTag == null ? "" : "(" + tLangTag + ")" + C_IME_LIST_ITEM, true, "unique (LangTag)->ImeListItem");
        if (tRecentKeyEnum != null && tKbType != null && tImmMap != null) {
            recordMethodCtor(C_KB_DEF,
                    "(Ljava/util/List;Ljava/lang/String;IJFJLjava/lang/String;J" + C_RECENT_KEY_ENUM + C_KB_TYPE + "II[" + C_KB_VIEW_DEF + "[IJJ" + C_IMM_MAP + C_IMM_MAP + ")V",
                    C_KB_DEF,
                    "(Ljava/util/List;Ljava/lang/String;IJFJLjava/lang/String;J" + tRecentKeyEnum + tKbType + "II[" + C_KB_VIEW_DEF + "[IJJ" + tImmMap + tImmMap + ")V",
                    "KeyboardDef main ctor");
        }
        if (tKbType != null && tExtraValues != null) {
            recordMethodCtor(C_KB_DEF_INFO, "(" + C_KB_TYPE + "JLjava/util/List;" + C_EXTRA_VALUES + ")V",
                    C_KB_DEF_INFO, "(" + tKbType + "JLjava/util/List;" + tExtraValues + ")V", "KeyboardDefInfo ctor");
        }
        if (tImmMap != null) {
            recordMethodCtor(C_KB_GROUP_DEF,
                    "(Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;[IIIZZZ" + C_IMM_MAP + C_OVERRIDE_XML + ")V",
                    C_KB_GROUP_DEF,
                    "(Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;[IIIZZZ" + tImmMap + C_OVERRIDE_XML + ")V",
                    "KeyboardGroupDef ctor");
        }
        recordMethodCtor(C_KB_SRC_XML, "(I)V", C_KB_SRC_XML, "(I)V", "KeyboardSource$Xml ctor");
        if (tViewTypeEnum != null && tDirEnum != null) {
            recordMethodCtor(C_KB_VIEW_DEF,
                    "(I" + C_VIEW_TYPE_ENUM + "ZIZZ" + C_DIR_ENUM + C_KEY_MAPPING_DEF + "[" + C_KB_VIEW_HANDLER + ")V",
                    C_KB_VIEW_DEF,
                    "(I" + tViewTypeEnum + "ZIZZ" + tDirEnum + C_KEY_MAPPING_DEF + "[" + C_KB_VIEW_HANDLER + ")V",
                    "KeyboardViewDef ctor");
        }

        // --- SoftKeyView & SoftKeyboardView ---
        {
            List<String> mCands = new ArrayList<>();
            if (mSkvIsShiftedMethod != null) mCands.add(mSkvIsShiftedMethod);
            recordMethod(C_SKV, "m", "(Z)V", mCands, true, "public final (Z)->V reading SoftKeyDef String");
            recordMethodExact(C_SKV, "n", "(" + C_SKV_LISTENER + ")V", C_SKV, false,
                    tSkvListener == null ? "" : "(" + tSkvListener + ")V", true, "setListener");

            List<String> fCands = new ArrayList<>();
            ClassDef skbv = classes.get(C_SKBV);
            if (skbv != null && fSkbvKeysMap != null) {
                for (Method m : methodsWithSig(skbv, false, "()V")) {
                    if (methodReadsOrWritesField(m, C_SKBV, fSkbvKeysMap, "Landroid/util/SparseArray;")
                            && methodCallsMethod(m, C_SKV, null, "(F)V")) {
                        fCands.add(m.getName());
                    }
                }
            }
            recordMethod(C_SKBV, "F", "()V", fCands, true, "iterates keys SparseArray and calls SoftKeyView.(F)V");
        }

        // --- DynamicKeyMappingManager (Ljlu;) ---
        if (tDynMgr != null) {
            recordMethodCtor(C_DYN_MGR, "()V", tDynMgr, "()V", "no-arg ctor");
        }
    }

    private void resolveEntryIfaceMethods() {
        ClassDef em = tEntryMgr == null ? null : classes.get(tEntryMgr);
        ClassDef ei = tEntryIface == null ? null : classes.get(tEntryIface);
        ClassDef impl = tEntryImpl == null ? null : classes.get(tEntryImpl);
        List<String> iCands = new ArrayList<>();
        List<String> qCands = new ArrayList<>();
        List<String> nCands = new ArrayList<>();
        if (em != null && tEntryIface != null && tImmList != null) {
            for (Method m : methodsWithSig(em, false, "(" + tImmList + "Z)V")) {
                for (InsnInfo ii : getInsns(m)) {
                    if (ii.op.startsWith("invoke-interface") && ii.ins instanceof ReferenceInstruction) {
                        MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                        if (tEntryIface.equals(mr.getDefiningClass())) {
                            if (tLangTag != null && jvmSig(mr).equals("()" + tLangTag)) iCands.add(mr.getName());
                            if ("()Ljava/lang/String;".equals(jvmSig(mr))) qCands.add(mr.getName());
                        }
                    }
                }
            }
        }
        // n(I)->CharSequence: in EntryImpl, delegates to EntryManager's delegate interface (EntryIface, I, false)->CharSequence
        if (impl != null && em != null && tEntryIface != null) {
            Set<String> emIfaces = new HashSet<>();
            emIfaces.add(tEntryMgr);
            for (Object io : em.getInterfaces()) emIfaces.add(String.valueOf(io));
            String helperSig = "(" + tEntryIface + "IZ)Ljava/lang/CharSequence;";
            for (Method m : methodsWithSig(impl, false, "(I)Ljava/lang/CharSequence;")) {
                List<InsnInfo> insns = getInsns(m);
                for (int idx = 0; idx < insns.size(); idx++) {
                    InsnInfo ii = insns.get(idx);
                    if (ii.op.startsWith("invoke-") && ii.ins instanceof ReferenceInstruction) {
                        MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                        if (emIfaces.contains(mr.getDefiningClass()) && helperSig.equals(jvmSig(mr))) {
                            int[] regs = getInvokeRegs(ii.ins);
                            if (regs.length == 4) {
                                Integer zArg = findPrevConstInt(insns, idx, regs[3]);
                                if (zArg != null && zArg == 0) {
                                    nCands.add(m.getName());
                                }
                            }
                        }
                    }
                }
            }
        }
        // Note: i() was already reported in resolveMethods only if added — overwrite-guard uses reportedKeys,
        // so resolve i() cleanly here before calling recordMethodExact? Wait: remove duplicate call above!
        // Since reportedKeys ignores duplicates, we instead call resolveEntryIfaceMethods before reporting i().
        if (iCands.isEmpty() && ei != null && tLangTag != null) {
            for (Method m : methodsWithSig(ei, false, "()" + tLangTag)) iCands.add(m.getName());
        }
        // If i() already got added as AMBIGUOUS above, replace it cleanly:
        reports.removeIf(r -> r.key.equals("M:" + C_ENTRY_IFACE + "->i()" + C_LANG_TAG));
        reportedKeys.remove("M:" + C_ENTRY_IFACE + "->i()" + C_LANG_TAG);
        recordMethod(C_ENTRY_IFACE, "i", "()" + C_LANG_TAG, iCands, true, "getLanguageTag called in EntryManager.T");
        recordMethod(C_ENTRY_IFACE, "n", "(I)Ljava/lang/CharSequence;", nCands, true, "delegates to EntryManager.(Entry,I,false)->CharSequence");
        recordMethod(C_ENTRY_IFACE, "q", "()Ljava/lang/String;", qCands, true, "getVariant called in EntryManager.T");
    }

    private void resolveActionBuilderMethods() {
        ClassDef ab = tActionBuilder == null ? null : classes.get(tActionBuilder);
        recordMethodCtor(C_ACTION_BUILDER, "()V", tActionBuilder, "()V", "no-arg ctor");
        recordMethodExact(C_ACTION_BUILDER, "c", "()" + C_ACTION_DEF, tActionBuilder, false, "()" + C_ACTION_DEF, true, "build");
        recordMethodExact(C_ACTION_BUILDER, "m", "([I[" + C_INTENTION + "[Ljava/lang/Object;)V", tActionBuilder, false,
                tIntention == null ? "" : "([I[" + tIntention + "[Ljava/lang/Object;)V", true, "setKeyDatas(arrays)");
        recordMethodExact(C_ACTION_BUILDER, "o", "([I)V", tActionBuilder, false, "([I)V", true, "setPopupIcons");

        // i(ActionDef)V: copies ActionDef keyDatas -> builder keyDatas (NOT merge/void helper — specifically the one copying ActionDef's keyDatas list via iput-object)
        List<String> iCands = new ArrayList<>();
        List<String> kCands = new ArrayList<>();
        List<String> lCands = new ArrayList<>();
        List<String> pCands = new ArrayList<>();
        if (ab != null && tImmList != null && tKeyData != null) {
            // i(ActionDef)V (18.8.4: k): 4-insn wrapper calling copyMeta(ActionDef) + copying ActionDef.keyDatas (ImmutableList)
            FieldReference adKeyDatasField = null;
            ClassDef ad = classes.get(C_ACTION_DEF);
            if (ad != null && tActionType != null) {
                String adSig = "(" + tActionType + tImmList + "ZZIZZZIILjava/lang/String;" + tImmList + "[IZ)V";
                Method adCtor = findMethodByRef(ad, "<init>", adSig);
                if (adCtor != null) adKeyDatasField = parseCtorParamToField(ad, adCtor).get(1);
            }
            for (Method m : methodsWithSig(ab, false, "(" + C_ACTION_DEF + ")V")) {
                List<InsnInfo> insns = getInsns(m);
                if (insns.size() <= 6 && adKeyDatasField != null
                        && methodReadsOrWritesField(m, C_ACTION_DEF, adKeyDatasField.getName(), tImmList)) {
                    int iputCount = 0;
                    for (InsnInfo ii : insns) if ("iput-object".equals(ii.op)) iputCount++;
                    if (iputCount == 1) iCands.add(m.getName());
                }
            }
            // k()V reset: clears all builder fields (many iput instructions, >= 10)
            for (Method m : methodsWithSig(ab, false, "()V")) {
                int iputCount = 0;
                for (InsnInfo ii : getInsns(m)) {
                    if (ii.op.startsWith("iput")) iputCount++;
                }
                if (iputCount >= 10) kCands.add(m.getName());
            }
            // Distinguish l(List<KeyData>)V vs p(List<String>)V
            for (Method m : methodsWithSig(ab, false, "(Ljava/util/List;)V")) {
                boolean refsKeyData = false;
                boolean refsStringArr = false;
                for (InsnInfo ii : getInsns(m)) {
                    if (ii.ins instanceof ReferenceInstruction) {
                        Reference ref = ((ReferenceInstruction) ii.ins).getReference();
                        if (ref instanceof TypeReference && tKeyData.equals(String.valueOf(ref))) refsKeyData = true;
                        if (ref instanceof FieldReference && C_ACTION_DEF.equals(((FieldReference) ref).getDefiningClass())
                                && "Ljava/lang/String;".equals(((FieldReference) ref).getType())) refsStringArr = true;
                        if (ref instanceof TypeReference && "Ljava/lang/String;".equals(String.valueOf(ref))) refsStringArr = true;
                    }
                }
                if (refsKeyData && !refsStringArr) lCands.add(m.getName());
                else if (refsStringArr && !refsKeyData) pCands.add(m.getName());
            }
            // Fallback: l(List) is tiny (copies list via ImmutableList.copyOf), p(List) checks String/empty/size
            if (lCands.isEmpty() || pCands.isEmpty()) {
                lCands.clear();
                pCands.clear();
                List<Method> listSetters = methodsWithSig(ab, false, "(Ljava/util/List;)V");
                if (listSetters.size() == 2) {
                    int s0 = getInsns(listSetters.get(0)).size();
                    int s1 = getInsns(listSetters.get(1)).size();
                    if (s0 < s1) { lCands.add(listSetters.get(0).getName()); pCands.add(listSetters.get(1).getName()); }
                    else if (s1 < s0) { lCands.add(listSetters.get(1).getName()); pCands.add(listSetters.get(0).getName()); }
                }
            }
        }
        recordMethod(C_ACTION_BUILDER, "i", "(" + C_ACTION_DEF + ")V", iCands, true, "simple ActionDef keyDatas copier");
        recordMethod(C_ACTION_BUILDER, "k", "()V", kCands, true, "reset (>=10 iputs)");
        recordMethod(C_ACTION_BUILDER, "l", "(Ljava/util/List;)V", lCands, true, "setKeyDatas(List)");
        recordMethod(C_ACTION_BUILDER, "p", "(Ljava/util/List;)V", pCands, true, "setPopupLabels(List)");
    }

    private void resolveSoftKeyBuilderMethods() {
        ClassDef sb = tSkBuilder == null ? null : classes.get(tSkBuilder);
        recordMethodCtor(C_SK_BUILDER, "()V", tSkBuilder, "()V", "no-arg ctor");
        recordMethodExact(C_SK_BUILDER, "b", "()" + C_SK_DEF, tSkBuilder, false, "()" + C_SK_DEF, true, "build");
        recordMethodExact(C_SK_BUILDER, "i", "(ILjava/lang/CharSequence;)V", tSkBuilder, false, "(ILjava/lang/CharSequence;)V", true, "addLabel");
        {
            List<String> pCands = new ArrayList<>();
            if (sb != null && tActionBuilder != null) {
                for (Method m : methodsWithSig(sb, false, "(" + C_ACTION_DEF + ")V")) {
                    if (methodReadsOrWritesField(m, tSkBuilder, null, tActionBuilder)
                            || methodCallsMethod(m, tActionBuilder, null, "()" + C_ACTION_DEF)) {
                        pCands.add(m.getName());
                    }
                }
            }
            recordMethod(C_SK_BUILDER, "p", "(" + C_ACTION_DEF + ")V", pCands, true, "addAction (merges via ActionDef$Builder)");
        }
        recordMethodExact(C_SK_BUILDER, "y", "(II)V", tSkBuilder, false, "(II)V", true, "addIcon");

        List<String> jCands = new ArrayList<>();
        List<String> kCands = new ArrayList<>();
        List<String> lCands = new ArrayList<>();
        List<String> tCands = new ArrayList<>();
        List<String> rCands = new ArrayList<>();
        if (sb != null) {
            for (Method m : methodsWithSig(sb, false, "()V")) {
                List<InsnInfo> insns = getInsns(m);
                int clearsEnum = 0, clearsList = 0, iputs = 0;
                for (InsnInfo ii : insns) {
                    if (ii.op.startsWith("iput")) iputs++;
                    if (ii.op.startsWith("invoke-virtual") && ii.ins instanceof ReferenceInstruction) {
                        MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                        if ("clear".equals(mr.getName())) {
                            if ("Ljava/util/EnumMap;".equals(mr.getDefiningClass())) clearsEnum++;
                            if ("Ljava/util/ArrayList;".equals(mr.getDefiningClass())) clearsList++;
                        }
                    }
                }
                if (iputs >= 10 && clearsEnum >= 1 && clearsList >= 2) {
                    tCands.add(m.getName());
                } else if (iputs == 0 && clearsEnum == 1 && clearsList == 0 && insns.size() <= 5) {
                    jCands.add(m.getName());
                } else if (iputs == 0 && clearsEnum == 0 && clearsList == 1 && insns.size() <= 10) {
                    kCands.add(m.getName());
                }
            }
            // Bridge method calling the real reset method (18.6.3: r() -> t(); 18.8.4: r() IS reset)
            if (tCands.size() == 1) {
                String realReset = tCands.get(0);
                for (Method m : methodsWithSig(sb, false, "()V")) {
                    if (m.getName().equals(realReset)) continue;
                    List<InsnInfo> insns = getInsns(m);
                    if (insns.size() <= 3 && methodCallsMethod(m, tSkBuilder, realReset, "()V")) {
                        rCands.add(m.getName());
                    }
                }
                if (rCands.isEmpty()) rCands.add(realReset);
            }
            // l(SoftKeyDef)V: copies actions (calls EnumMap.clear())
            for (Method m : methodsWithSig(sb, false, "(" + C_SK_DEF + ")V")) {
                if (methodCallsMethod(m, "Ljava/util/EnumMap;", "clear", "()V")) {
                    lCands.add(m.getName());
                }
            }
        }
        mSkBuilderReset = recordMethod(C_SK_BUILDER, "t", "()V", tCands, true, "real reset (>=10 iputs, clears EnumMap + 2 ArrayLists)");
        mSkBuilderResetBridge = recordMethod(C_SK_BUILDER, "r", "()V", rCands, true, "reset bridge (or reset itself)");
        recordMethod(C_SK_BUILDER, "j", "()V", jCands, true, "clearActions (EnumMap.clear)");
        recordMethod(C_SK_BUILDER, "k", "()V", kCands, true, "clearLabels (ArrayList.clear)");
        recordMethod(C_SK_BUILDER, "l", "(" + C_SK_DEF + ")V", lCands, true, "copyFrom(SoftKeyDef) clearing EnumMap");
    }

    private void resolveKeyboardLifecycleMethods() {
        ClassDef lp = classes.get(C_LATIN_PRIME);
        ClassDef jp = classes.get(C_JP_PRIME);
        ClassDef nm = classes.get(C_NUM_MODE);
        ClassDef ak = classes.get(C_ABSTRACT_KB);
        ClassDef kb = classes.get(C_KEYBOARD);

        String initSigTarget = (tKbDelegate == null || tKbType == null) ? ""
                : "(Landroid/content/Context;" + tKbDelegate + C_KB_DEF + C_IME_DEF + tKbType + ")V";
        String initSigOld = "(Landroid/content/Context;" + C_KB_DELEGATE + C_KB_DEF + C_IME_DEF + C_KB_TYPE + ")V";

        // Identify f()V (onDeactivate) structurally: Keyboard's ()V overridden by BOTH LatinPrimeKeyboard and JapanesePrimeKeyboard
        // that is NOT onClosing()V and NOT void helper (public, non-final in LP, non-synthetic)
        List<String> fCands = new ArrayList<>();
        if (lp != null && jp != null && kb != null) {
            Set<String> jpVoid = new HashSet<>();
            for (Method m : methodsWithSig(jp, false, "()V")) {
                if (!Modifier.isStatic(m.getAccessFlags()) && Modifier.isPublic(m.getAccessFlags())) {
                    jpVoid.add(m.getName());
                }
            }
            for (Method m : methodsWithSig(lp, false, "()V")) {
                String n = m.getName();
                if (!Modifier.isPublic(m.getAccessFlags()) || "onClosing".equals(n)) continue;
                if (jpVoid.contains(n) && findMethodByRef(kb, n, "()V") != null) {
                    fCands.add(n);
                }
            }
        }
        String fName = fCands.size() == 1 ? fCands.get(0) : null;

        // cz()Ljava/lang/String; on LatinPrimeKeyboard: calls Keyboard.al()String (or cS) + A11yHelper.u()Z
        List<String> czCands = new ArrayList<>();
        if (lp != null && tA11yHelper != null) {
            for (Method m : methodsWithSig(lp, false, "()Ljava/lang/String;")) {
                if (methodCallsMethod(m, C_KEYBOARD, null, "()Ljava/lang/String;")
                        && methodCallsMethod(m, tA11yHelper, null, "()Z")) {
                    czCands.add(m.getName());
                }
            }
        }
        recordMethod(C_LATIN_PRIME, "cz", "()Ljava/lang/String;", czCands, true, "calls Keyboard label method + A11yHelper.u()");

        // LatinPrimeKeyboard methods
        recordMethodCtor(C_LATIN_PRIME, initSigOld, C_LATIN_PRIME, initSigTarget, "5-arg ctor");
        recordMethodExact(C_LATIN_PRIME, "cF", "(JJ)V", C_LATIN_PRIME, false, "(JJ)V", true, "onStateChanged");
        recordMethodExact(C_LATIN_PRIME, "e", "(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V",
                C_LATIN_PRIME, false, "(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V", true, "onActivate");
        recordMethodExact(C_LATIN_PRIME, "eh", "(" + C_SKBV + C_KB_VIEW_DEF + ")V",
                C_LATIN_PRIME, false, "(" + C_SKBV + C_KB_VIEW_DEF + ")V", true, "onKeyboardViewCreated");
        recordMethodExact(C_LATIN_PRIME, "ei", "(IIII)V", C_ABSTRACT_KB, false, "(IIII)V", true, "AbstractKeyboard.onSelectionChanged");
        recordMethod(C_LATIN_PRIME, "f", "()V", fName == null ? Collections.emptyList() : Collections.singletonList(fName), true, "onDeactivate shared by LP/JP/Keyboard");
        recordMethodExact(C_LATIN_PRIME, "m", "(" + C_EVENT + ")Z", C_LATIN_PRIME, false,
                tEvent == null ? "" : "(" + tEvent + ")Z", true, "consumeEvent");

        // JapanesePrimeKeyboard methods
        recordMethodCtor(C_JP_PRIME, initSigOld, C_JP_PRIME, initSigTarget, "5-arg ctor");
        recordMethodExact(C_JP_PRIME, "cF", "(JJ)V", C_JP_PRIME, false, "(JJ)V", true, "onStateChanged");
        recordMethodExact(C_JP_PRIME, "e", "(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V",
                C_JP_PRIME, false, "(Landroid/view/inputmethod/EditorInfo;Ljava/lang/Object;)V", true, "onActivate");
        recordMethodExact(C_JP_PRIME, "eh", "(" + C_SKBV + C_KB_VIEW_DEF + ")V",
                C_JP_PRIME, false, "(" + C_SKBV + C_KB_VIEW_DEF + ")V", true, "onKeyboardViewCreated");
        recordMethodExact(C_JP_PRIME, "ei", "(IIII)V", C_ABSTRACT_KB, false, "(IIII)V", true, "AbstractKeyboard.onSelectionChanged");
        recordMethod(C_JP_PRIME, "f", "()V", fName == null ? Collections.emptyList() : Collections.singletonList(fName), true, "onDeactivate shared by LP/JP/Keyboard");
        recordMethodExact(C_JP_PRIME, "m", "(" + C_EVENT + ")Z", C_JP_PRIME, false,
                tEvent == null ? "" : "(" + tEvent + ")Z", true, "consumeEvent");

        // LatinKeyboardWithNumberMode.cQ(JJ)I
        recordMethodExact(C_NUM_MODE, "cQ", "(JJ)I", C_NUM_MODE, false, "(JJ)I", true, "getStateAnnouncementResId");
    }

    private String recordMethodQuiet(String owner, boolean isStatic, String sig) {
        ClassDef cd = classes.get(owner);
        if (cd == null || sig.isEmpty()) return null;
        List<Method> ms = methodsWithSig(cd, isStatic, sig);
        return ms.size() == 1 ? ms.get(0).getName() : null;
    }

    // ==================== PHASE 4: RESOURCE IDS (R) ====================

    private void resolveResourceIds() {
        // 1. CustomStudioJapanesePrimeKeyboard: 0x7f1405ae (u()Z == true, formatted [Object) and 0x7f141115 (empty fallback)
        {
            List<Integer> fmtTrueCands = new ArrayList<>();
            List<Integer> fallbackCands = new ArrayList<>();
            ClassDef lp = classes.get(C_LATIN_PRIME);
            if (lp != null && tA11yHelper != null) {
                for (Method m : methodsWithSig(lp, false, "()Ljava/lang/String;")) {
                    if (!methodCallsMethod(m, C_KEYBOARD, null, "()Ljava/lang/String;")
                            || !methodCallsMethod(m, tA11yHelper, null, "()Z")) continue;
                    List<InsnInfo> insns = getInsns(m);
                    // Map offset -> index for branch target inspection
                    Map<Integer, Integer> off2idx = new HashMap<>();
                    for (int i = 0; i < insns.size(); i++) off2idx.put(insns.get(i).offset, i);

                    // Find `invoke-interface A11yHelper.u()Z`, `move-result r`, `if-eqz/if-nez r -> target`
                    for (int i = 0; i < insns.size(); i++) {
                        InsnInfo ii = insns.get(i);
                        if (ii.op.startsWith("invoke-interface") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tA11yHelper.equals(mr.getDefiningClass()) && "()Z".equals(jvmSig(mr))) {
                                int resReg = -1;
                                for (int j = i + 1; j < Math.min(insns.size(), i + 3); j++) {
                                    if ("move-result".equals(insns.get(j).op)) {
                                        resReg = ((OneRegisterInstruction) insns.get(j).ins).getRegisterA();
                                        break;
                                    }
                                }
                                if (resReg >= 0) {
                                    for (int j = i + 1; j < Math.min(insns.size(), i + 8); j++) {
                                        InsnInfo bj = insns.get(j);
                                        if (("if-eqz".equals(bj.op) || "if-nez".equals(bj.op))
                                                && ((OneRegisterInstruction) bj.ins).getRegisterA() == resReg) {
                                            int fallIdx = j + 1;
                                            int tgtOff = bj.offset + ((OffsetInstruction) bj.ins).getCodeOffset();
                                            Integer tgtIdx = off2idx.get(tgtOff);
                                            int trueIdx = "if-eqz".equals(bj.op) ? fallIdx : (tgtIdx == null ? -1 : tgtIdx);
                                            Integer lit = findNextStringResId(insns, trueIdx, "(I[Ljava/lang/Object;)Ljava/lang/String;");
                                            if (lit != null) fmtTrueCands.add(lit);
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                        if (ii.op.startsWith("invoke-virtual") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if ("Landroid/content/Context;".equals(mr.getDefiningClass())
                                    && "getString".equals(mr.getName())
                                    && "(I)Ljava/lang/String;".equals(jvmSig(mr))) {
                                int[] regs = getInvokeRegs(ii.ins);
                                if (regs.length == 2) {
                                    Integer lit = findPrevConstInt(insns, i, regs[1]);
                                    if (lit != null && (lit & 0xff000000) == 0x7f000000) {
                                        fallbackCands.add(lit);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            recordRes(C_STUDIO_JP, "0x7f1405ae", fmtTrueCands, "LatinPrimeKeyboard label formatted string (u()==true)");
            recordRes(C_STUDIO_JP, "0x7f141115", fallbackCands, "LatinPrimeKeyboard label empty fallback string");
        }

        // 2. CustomStudioNumberModePrimeKeyboard: 0x7f1402a1 (off) and 0x7f1402a2 (on)
        {
            List<Integer> onCands = new ArrayList<>();
            List<Integer> offCands = new ArrayList<>();
            ClassDef nm = classes.get(C_NUM_MODE);
            if (nm != null && tKbStateUtil != null) {
                for (Method m : methodsWithSig(nm, false, "(JJ)I")) {
                    List<InsnInfo> insns = getInsns(m);
                    Map<Integer, Integer> off2idx = new HashMap<>();
                    for (int i = 0; i < insns.size(); i++) off2idx.put(insns.get(i).offset, i);
                    for (int i = 0; i < insns.size(); i++) {
                        InsnInfo ii = insns.get(i);
                        if (ii.op.startsWith("invoke-static") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tKbStateUtil.equals(mr.getDefiningClass()) && "(J)Z".equals(jvmSig(mr))) {
                                int resReg = -1;
                                if (i + 1 < insns.size() && "move-result".equals(insns.get(i + 1).op)) {
                                    resReg = ((OneRegisterInstruction) insns.get(i + 1).ins).getRegisterA();
                                }
                                if (resReg >= 0 && i + 2 < insns.size()) {
                                    InsnInfo bj = insns.get(i + 2);
                                    if (("if-eqz".equals(bj.op) || "if-nez".equals(bj.op))
                                            && ((OneRegisterInstruction) bj.ins).getRegisterA() == resReg) {
                                        int fallIdx = i + 3;
                                        Integer tgtIdx = off2idx.get(bj.offset + ((OffsetInstruction) bj.ins).getCodeOffset());
                                        int trueIdx = "if-eqz".equals(bj.op) ? fallIdx : (tgtIdx == null ? -1 : tgtIdx);
                                        int falseIdx = "if-eqz".equals(bj.op) ? (tgtIdx == null ? -1 : tgtIdx) : fallIdx;
                                        Integer onLit = findFirstResConst(insns, trueIdx, 3);
                                        Integer offLit = findFirstResConst(insns, falseIdx, 3);
                                        if (onLit != null) onCands.add(onLit);
                                        if (offLit != null) offCands.add(offLit);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            recordRes(C_STUDIO_NUM, "0x7f1402a1", offCands, "LatinKeyboardWithNumberMode off string");
            recordRes(C_STUDIO_NUM, "0x7f1402a2", onCands, "LatinKeyboardWithNumberMode on string");
        }

        // 3. GboardBridge: 0x7f0b02e7 from EditTrackingImeWrapper (ImeDef)->String ExtraValues lookup
        {
            List<Integer> cands = new ArrayList<>();
            ClassDef ew = classes.get(C_EDIT_WRAPPER);
            if (ew != null && tExtraValues != null) {
                for (Method m : methodsWithSig(ew, true, "(" + C_IME_DEF + ")Ljava/lang/String;")) {
                    List<InsnInfo> insns = getInsns(m);
                    for (int i = 0; i < insns.size(); i++) {
                        InsnInfo ii = insns.get(i);
                        if (ii.op.startsWith("invoke-virtual") && ii.ins instanceof ReferenceInstruction) {
                            MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                            if (tExtraValues.equals(mr.getDefiningClass())
                                    && "(ILjava/lang/String;)Ljava/lang/CharSequence;".equals(jvmSig(mr))) {
                                int[] regs = getInvokeRegs(ii.ins);
                                if (regs.length == 3) {
                                    Integer lit = findPrevConstInt(insns, i, regs[1]);
                                    if (lit != null && (lit & 0xff000000) == 0x7f000000) cands.add(lit);
                                }
                            }
                        }
                    }
                }
            }
            recordRes(C_STUDIO_BRIDGE, "0x7f0b02e7", cands, "EditTrackingImeWrapper ExtraValues class attr id");
        }
    }

    private static Integer findNextStringResId(List<InsnInfo> insns, int startIdx, String getStringSig) {
        if (startIdx < 0) return null;
        for (int i = startIdx; i < Math.min(insns.size(), startIdx + 10); i++) {
            InsnInfo ii = insns.get(i);
            if (ii.op.startsWith("invoke-virtual") && ii.ins instanceof ReferenceInstruction) {
                MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                if ("Landroid/content/Context;".equals(mr.getDefiningClass())
                        && "getString".equals(mr.getName()) && getStringSig.equals(jvmSig(mr))) {
                    int[] regs = getInvokeRegs(ii.ins);
                    if (regs.length >= 2) {
                        Integer lit = findPrevConstInt(insns, i, regs[1]);
                        if (lit != null && (lit & 0xff000000) == 0x7f000000) return lit;
                    }
                }
            }
        }
        return null;
    }

    private static Integer findFirstResConst(List<InsnInfo> insns, int startIdx, int window) {
        if (startIdx < 0) return null;
        for (int i = startIdx; i < Math.min(insns.size(), startIdx + window); i++) {
            InsnInfo ii = insns.get(i);
            if (ii.op.startsWith("const") && !ii.op.startsWith("const-string") && !ii.op.startsWith("const-class")
                    && ii.ins instanceof NarrowLiteralInstruction) {
                int v = ((NarrowLiteralInstruction) ii.ins).getNarrowLiteral();
                if ((v & 0xff000000) == 0x7f000000) return v;
            }
        }
        return null;
    }

    private static Integer findPrevConstInt(List<InsnInfo> insns, int beforeIdx, int reg) {
        for (int i = beforeIdx - 1; i >= Math.max(0, beforeIdx - 10); i--) {
            InsnInfo ii = insns.get(i);
            if (ii.op.startsWith("const") && !ii.op.startsWith("const-string") && !ii.op.startsWith("const-class")
                    && ii.ins instanceof OneRegisterInstruction && ii.ins instanceof NarrowLiteralInstruction
                    && ((OneRegisterInstruction) ii.ins).getRegisterA() == reg) {
                return ((NarrowLiteralInstruction) ii.ins).getNarrowLiteral();
            }
        }
        return null;
    }

    // ==================== PHASE 5: REFLECTIVE STRINGS (S) ====================

    private void resolveReflectiveStrings() {
        ClassDef ak = classes.get(C_ABSTRACT_KB);
        recordStr(C_STUDIO_CTRL, "A",
                (ak == null || tKbDelegate == null) ? Collections.emptyList() : fieldNames(fieldsOfType(ak, false, tKbDelegate)),
                "AbstractKeyboard KeyboardDelegate field name");
        recordStr(C_STUDIO_CTRL, "B",
                ak == null ? Collections.emptyList() : fieldNames(fieldsOfType(ak, false, C_KB_DEF)),
                "AbstractKeyboard KeyboardDef field name");

        // StudioRuntimeCompiler: "l" -> SoftKeyView saved visibility int field passed to setVisibility(this.<field>)
        List<String> visCands = new ArrayList<>();
        ClassDef skv = classes.get(C_SKV);
        if (skv != null) {
            for (Method m : methodsWithSig(skv, false, "()V")) {
                List<InsnInfo> insns = getInsns(m);
                for (int i = 0; i < insns.size(); i++) {
                    InsnInfo ii = insns.get(i);
                    if (ii.op.startsWith("invoke-virtual") && ii.ins instanceof ReferenceInstruction) {
                        MethodReference mr = (MethodReference) ((ReferenceInstruction) ii.ins).getReference();
                        if (C_SKV.equals(mr.getDefiningClass()) && "setVisibility".equals(mr.getName()) && "(I)V".equals(jvmSig(mr))) {
                            int[] regs = getInvokeRegs(ii.ins);
                            if (regs.length == 2) {
                                for (int j = i - 1; j >= Math.max(0, i - 4); j--) {
                                    InsnInfo pj = insns.get(j);
                                    if ("iget".equals(pj.op) && pj.ins instanceof TwoRegisterInstruction
                                            && pj.ins instanceof ReferenceInstruction
                                            && ((TwoRegisterInstruction) pj.ins).getRegisterA() == regs[1]) {
                                        FieldReference fr = (FieldReference) ((ReferenceInstruction) pj.ins).getReference();
                                        if (C_SKV.equals(fr.getDefiningClass()) && "I".equals(fr.getType())) {
                                            visCands.add(fr.getName());
                                        }
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        recordStr(C_STUDIO_COMPILER, "l", visCands, "SoftKeyView saved visibility int field");
    }

    // ==================== CLI ====================

    private void printReport() {
        int matched = 0, warn = 0, missing = 0, ambiguous = 0;
        for (ReportEntry r : reports) {
            System.out.println("SYMBOL_REPORT " + r.key + " " + r.status + " " + r.detail);
            switch (r.status) {
                case STATUS_MATCHED: matched++; break;
                case STATUS_WARN: warn++; break;
                case STATUS_MISSING: missing++; break;
                case STATUS_AMBIGUOUS: ambiguous++; break;
            }
        }
        System.out.println("SUMMARY matched=" + matched + " warn=" + warn
                + " missing=" + missing + " ambiguous=" + ambiguous + " total=" + reports.size());
    }

    private boolean allRequiredMatched() {
        for (ReportEntry r : reports) {
            if (r.required && !STATUS_MATCHED.equals(r.status)) return false;
        }
        return true;
    }

    private void writeMap(Path outPath) throws Exception {
        List<String> cLines = new ArrayList<>();
        List<String> fLines = new ArrayList<>();
        List<String> ffLines = new ArrayList<>();
        List<String> mLines = new ArrayList<>();
        List<String> rLines = new ArrayList<>();
        List<String> sLines = new ArrayList<>();
        for (ReportEntry r : reports) {
            if (r.tsvLine == null) continue;
            if (r.tsvLine.startsWith("FF\t")) {
                ffLines.add(r.tsvLine);
                continue;
            }
            char kind = r.tsvLine.charAt(0);
            if (kind == 'C') cLines.add(r.tsvLine);
            else if (kind == 'F') fLines.add(r.tsvLine);
            else if (kind == 'M') mLines.add(r.tsvLine);
            else if (kind == 'R') rLines.add(r.tsvLine);
            else if (kind == 'S') sLines.add(r.tsvLine);
        }
        Collections.sort(cLines);
        Collections.sort(fLines);
        Collections.sort(ffLines);
        Collections.sort(mLines);
        Collections.sort(rLines);
        Collections.sort(sLines);
        StringBuilder sb = new StringBuilder();
        for (String l : cLines) sb.append(l).append('\n');
        for (String l : fLines) sb.append(l).append('\n');
        for (String l : ffLines) sb.append(l).append('\n');
        for (String l : mLines) sb.append(l).append('\n');
        for (String l : rLines) sb.append(l).append('\n');
        for (String l : sLines) sb.append(l).append('\n');
        Path parent = outPath.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.write(outPath, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws Exception {
        String outFile = null;
        boolean checkMode = false;
        List<File> inDexes = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if ("--out".equals(a)) {
                if (i + 1 >= args.length) {
                    System.err.println("Missing path after --out");
                    System.exit(2);
                }
                outFile = args[++i];
            } else if ("--check".equals(a)) {
                checkMode = true;
            } else if (a.startsWith("--")) {
                System.err.println("Unknown option: " + a);
                System.exit(2);
            } else {
                inDexes.add(new File(a));
            }
        }
        if ((outFile == null && !checkMode) || inDexes.isEmpty()) {
            System.err.println("Usage: ResolveGboardSymbols [--out <symbols.map>] [--check] <in_dex_1> [<in_dex_2> ...]");
            System.exit(2);
        }

        ResolveGboardSymbols resolver = new ResolveGboardSymbols();
        resolver.loadDexFiles(inDexes);
        resolver.resolveAll();

        boolean ok = resolver.allRequiredMatched();
        if (checkMode) {
            resolver.printReport();
        } else if (!ok) {
            for (ReportEntry r : resolver.reports) {
                if (r.required && !STATUS_MATCHED.equals(r.status)) {
                    System.err.println("SYMBOL_REPORT " + r.key + " " + r.status + " " + r.detail);
                }
            }
        }
        if (outFile != null && ok) {
            resolver.writeMap(Path.of(outFile));
        }
        System.exit(ok ? 0 : 1);
    }
}
