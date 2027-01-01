import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.HiddenApiRestriction;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.base.BaseAnnotationElement;
import com.android.tools.smali.dexlib2.base.BaseMethodParameter;
import com.android.tools.smali.dexlib2.base.BaseTryBlock;
import com.android.tools.smali.dexlib2.base.reference.BaseCallSiteReference;
import com.android.tools.smali.dexlib2.base.reference.BaseMethodProtoReference;
import com.android.tools.smali.dexlib2.base.reference.BaseReference;
import com.android.tools.smali.dexlib2.base.reference.BaseStringReference;
import com.android.tools.smali.dexlib2.builder.BuilderDebugItem;
import com.android.tools.smali.dexlib2.builder.BuilderInstruction;
import com.android.tools.smali.dexlib2.builder.BuilderTryBlock;
import com.android.tools.smali.dexlib2.builder.MethodLocation;
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation;
import com.android.tools.smali.dexlib2.builder.debug.BuilderEndLocal;
import com.android.tools.smali.dexlib2.builder.debug.BuilderEpilogueBegin;
import com.android.tools.smali.dexlib2.builder.debug.BuilderLineNumber;
import com.android.tools.smali.dexlib2.builder.debug.BuilderPrologueEnd;
import com.android.tools.smali.dexlib2.builder.debug.BuilderRestartLocal;
import com.android.tools.smali.dexlib2.builder.debug.BuilderSetSourceFile;
import com.android.tools.smali.dexlib2.builder.debug.BuilderStartLocal;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction12x;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction20bc;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21ih;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21s;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22c;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22x;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31c;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31i;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction32x;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction45cc;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction4rcc;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.dexbacked.raw.HeaderItem;
import com.android.tools.smali.dexlib2.iface.Annotation;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.ExceptionHandler;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.MultiDexContainer;
import com.android.tools.smali.dexlib2.iface.debug.DebugItem;
import com.android.tools.smali.dexlib2.iface.debug.EndLocal;
import com.android.tools.smali.dexlib2.iface.debug.EpilogueBegin;
import com.android.tools.smali.dexlib2.iface.debug.LineNumber;
import com.android.tools.smali.dexlib2.iface.debug.PrologueEnd;
import com.android.tools.smali.dexlib2.iface.debug.RestartLocal;
import com.android.tools.smali.dexlib2.iface.debug.SetSourceFile;
import com.android.tools.smali.dexlib2.iface.debug.StartLocal;
import com.android.tools.smali.dexlib2.iface.instruction.DualReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction20bc;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction21c;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction22c;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction31c;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction45cc;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction4rcc;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodHandleReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.Reference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import com.android.tools.smali.dexlib2.iface.value.AnnotationEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.EncodedValue;
import com.android.tools.smali.dexlib2.iface.value.EnumEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.FieldEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.MethodEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.MethodHandleEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.MethodTypeEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.TypeEncodedValue;
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotation;
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotationElement;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableCallSiteReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodHandleReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodProtoReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableAnnotationEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableArrayEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableEncodedValueFactory;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableEnumEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableFieldEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodHandleEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableMethodTypeEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableStringEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableTypeEncodedValue;
import com.android.tools.smali.dexlib2.writer.builder.BuilderField;
import com.android.tools.smali.dexlib2.writer.builder.BuilderMethod;
import com.android.tools.smali.dexlib2.writer.builder.BuilderMethodProtoReference;
import com.android.tools.smali.dexlib2.writer.builder.BuilderMethodReference;
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.google.common.collect.ImmutableSet;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Remaps a compiled baseline DEX (dex/studio.dex or dex/dynamic.dex) to match a target
 * Gboard APK's obfuscated names using a symbols.map TSV produced by ResolveGboardSymbols.
 *
 * Backed directly by apktool.jar's bundled dexlib2 (DexBuilder + MutableMethodImplementation),
 * with zero extra dependencies. (apktool.jar R8-strips dexlib2.rewriter and DexPool.)
 *
 * Usage:
 *   java -cp dex:<apktool.jar> RemapDex <symbols.map> <in.dex> <out.dex>
 */
public final class RemapDex {

    private static final int ACC_PRIVATE = 0x0002;
    private static final int ACC_STATIC = 0x0008;
    private static final int MAX_GET_FIELD_TRACE_STEPS = 24;
    private static final Pattern DESC_TOKEN_PATTERN = Pattern.compile("L[a-zA-Z0-9_/$]+;");
    private static final Map<String, Opcode> OPCODES_BY_MNEMONIC = buildOpcodeMap();
    private static final Opcode OP_CONST = requireOpcode("const");
    private static final Opcode OP_CONST_4 = requireOpcode("const/4");
    private static final Opcode OP_CONST_16 = requireOpcode("const/16");
    private static final Opcode OP_CONST_HIGH16 = requireOpcode("const/high16");
    private static final Opcode OP_GOTO = requireOpcode("goto");
    private static final Opcode OP_INVOKE_VIRTUAL = requireOpcode("invoke-virtual");
    private static final Opcode OP_INVOKE_VIRTUAL_RANGE = requireOpcode("invoke-virtual/range");
    private static final Opcode OP_THROW = requireOpcode("throw");
    private static final Opcode OP_MOVE_OBJECT = requireOpcode("move-object");
    private static final Opcode OP_MOVE_OBJECT_FROM16 = requireOpcode("move-object/from16");
    private static final Opcode OP_MOVE_OBJECT_16 = requireOpcode("move-object/16");
    private static final Opcode OP_IGET_OBJECT = requireOpcode("iget-object");
    private static final Opcode OP_CHECK_CAST = requireOpcode("check-cast");

    private static Map<String, Opcode> buildOpcodeMap() {
        Map<String, Opcode> map = new HashMap<>();
        for (Opcode op : Opcode.values()) {
            map.put(op.name, op);
        }
        return map;
    }

    private static Opcode requireOpcode(String mnemonic) {
        Opcode op = OPCODES_BY_MNEMONIC.get(mnemonic);
        if (op == null) {
            throw new IllegalStateException("Opcode not found for mnemonic: " + mnemonic);
        }
        return op;
    }

    private static final class FlattenedFieldTarget {
        final String outerOwner;
        final String targetOuterFieldName;

        FlattenedFieldTarget(String outerOwner, String targetOuterFieldName) {
            this.outerOwner = outerOwner;
            this.targetOuterFieldName = targetOuterFieldName;
        }
    }

    private final Map<String, String> classMap = new HashMap<>();
    private final Set<String> newClassDescs = new HashSet<>();
    private final Set<String> danglingOldClasses = new HashSet<>();
    private final Map<String, String> fieldMap = new HashMap<>();
    private final Set<String> flattenedOuterFields = new HashSet<>();
    private final Map<String, FlattenedFieldTarget> flattenedMemberMap = new HashMap<>();
    private final Map<String, String> methodMap = new HashMap<>();
    private final Map<String, Map<Integer, Integer>> resMap = new HashMap<>();
    private final Map<String, Map<String, String>> strMap = new HashMap<>();

    private final Map<String, String> superMap = new HashMap<>();
    private final Map<String, List<String>> ifaceMap = new HashMap<>();
    private final Set<String> directNonVirtualMethods = new HashSet<>();

    private long fieldRewrites;
    private long methodRewrites;
    private long resRewrites;
    private long strRewrites;

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("Usage: java -cp dex:<apktool.jar> RemapDex <symbols.map> <in.dex> <out.dex>");
            System.exit(2);
        }
        File mapFile = new File(args[0]);
        File inFile = new File(args[1]);
        File outFile = new File(args[2]);

        if (!mapFile.isFile()) {
            throw new IOException("symbols.map not found: " + mapFile);
        }
        if (!inFile.isFile()) {
            throw new IOException("input DEX not found: " + inFile);
        }
        if (inFile.getCanonicalFile().equals(outFile.getCanonicalFile())) {
            throw new IllegalArgumentException("Refusing to overwrite input DEX in place: " + inFile);
        }

        RemapDex remapper = new RemapDex();
        remapper.loadSymbolsMap(mapFile.toPath());
        remapper.run(inFile, outFile);
    }

    private void loadSymbolsMap(Path mapPath) throws IOException {
        try (BufferedReader br = Files.newBufferedReader(mapPath, StandardCharsets.UTF_8)) {
            String rawLine;
            int lineNo = 0;
            while ((rawLine = br.readLine()) != null) {
                lineNo++;
                String line = rawLine.endsWith("\r") ? rawLine.substring(0, rawLine.length() - 1) : rawLine;
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\t", -1);
                String kind = parts[0];
                switch (kind) {
                    case "C":
                        requireParts(parts, 3, lineNo, kind);
                        classMap.put(parts[1], parts[2]);
                        newClassDescs.add(parts[2]);
                        break;
                    case "F":
                        requireParts(parts, 5, lineNo, kind);
                        fieldMap.put(fieldKey(parts[1], parts[2], parts[3]), parts[4]);
                        break;
                    case "FF": {
                        requireParts(parts, 7, lineNo, kind);
                        String outerOwner = parts[1];
                        String outerField = parts[2];
                        String nestedClass = parts[3];
                        String nestedField = parts[4];
                        String nestedType = parts[5];
                        String targetOuterField = parts[6];
                        flattenedOuterFields.add(fieldKey(outerOwner, outerField, nestedClass));
                        flattenedMemberMap.put(
                            fieldKey(nestedClass, nestedField, nestedType),
                            new FlattenedFieldTarget(outerOwner, targetOuterField));
                        danglingOldClasses.add(nestedClass);
                        break;
                    }
                    case "M":
                        requireParts(parts, 5, lineNo, kind);
                        methodMap.put(methodKey(parts[1], parts[2], parts[3]), parts[4]);
                        break;
                    case "R": {
                        requireParts(parts, 4, lineNo, kind);
                        int oldVal = parseIntLiteral(parts[2], lineNo);
                        int newVal = parseIntLiteral(parts[3], lineNo);
                        if (oldVal != newVal) {
                            resMap.computeIfAbsent(parts[1], k -> new HashMap<>()).put(oldVal, newVal);
                        }
                        break;
                    }
                    case "S":
                        requireParts(parts, 4, lineNo, kind);
                        if (!parts[2].equals(parts[3])) {
                            strMap.computeIfAbsent(parts[1], k -> new HashMap<>()).put(parts[2], parts[3]);
                        }
                        break;
                    default:
                        throw new IllegalArgumentException(
                            "Unknown symbols.map record type '" + kind + "' at line " + lineNo);
                }
            }
        }
        for (Map.Entry<String, String> e : classMap.entrySet()) {
            String oldDesc = e.getKey();
            String newDesc = e.getValue();
            if (!oldDesc.equals(newDesc) && !newClassDescs.contains(oldDesc)) {
                danglingOldClasses.add(oldDesc);
            }
        }
    }

    private static void requireParts(String[] parts, int expected, int lineNo, String kind) {
        if (parts.length != expected) {
            throw new IllegalArgumentException(
                "Invalid '" + kind + "' record at line " + lineNo
                    + ": expected " + expected + " tab-separated fields, got " + parts.length);
        }
    }

    private static int parseIntLiteral(String s, int lineNo) {
        try {
            if (s.startsWith("0x") || s.startsWith("0X")) {
                return Integer.parseUnsignedInt(s.substring(2), 16);
            }
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid integer literal '" + s + "' at line " + lineNo, e);
        }
    }

    private static String fieldKey(String owner, String name, String type) {
        return owner + '\0' + name + '\0' + type;
    }

    private static String methodKey(String owner, String name, String sig) {
        return owner + '\0' + name + '\0' + sig;
    }

    private static String methodSig(List<?> params, String ret) {
        StringBuilder sb = new StringBuilder();
        sb.append('(');
        if (params != null) {
            for (Object p : params) {
                if (p instanceof BaseMethodParameter) {
                    sb.append(((BaseMethodParameter) p).getType());
                } else {
                    sb.append(String.valueOf(p));
                }
            }
        }
        sb.append(')');
        sb.append(ret);
        return sb.toString();
    }

    private void run(File inFile, File outFile) throws Exception {
        DexBackedDexFile inDex = loadDex(inFile, null);
        int dexVer = HeaderItem.getVersion(inDex.dexBuffer.buf, inDex.dexBuffer.baseOffset);
        Opcodes targetOpcodes = resolveOpcodes(inDex, dexVer);
        inDex = loadDex(inFile, targetOpcodes);

        int inClassCount = inDex.classSection.size();
        List<ClassDef> inClasses = new ArrayList<>(inClassCount);
        for (int i = 0; i < inClassCount; i++) {
            ClassDef cd = (ClassDef) inDex.classSection.get(i);
            inClasses.add(cd);
            String type = cd.getType();
            String sup = cd.getSuperclass();
            if (sup != null) {
                superMap.put(type, sup);
            }
            List<?> ifaces = cd.getInterfaces();
            if (ifaces != null && !ifaces.isEmpty()) {
                List<String> copy = new ArrayList<>(ifaces.size());
                for (Object iface : ifaces) {
                    copy.add((String) iface);
                }
                ifaceMap.put(type, copy);
            }
            for (Object mObj : cd.getDirectMethods()) {
                Method m = (Method) mObj;
                if ((m.getAccessFlags() & (ACC_PRIVATE | ACC_STATIC)) != 0) {
                    directNonVirtualMethods.add(
                        methodKey(type, m.getName(), methodSig(m.getParameters(), m.getReturnType())));
                }
            }
        }
        seedKnownInheritance();

        DexBuilder builder = new DexBuilder(targetOpcodes);
        for (ClassDef cd : inClasses) {
            rewriteClassDef(builder, cd);
        }

        File parent = outFile.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create output directory: " + parent);
        }
        File tmpFile = File.createTempFile("remapdex_", ".dex.tmp", parent);
        boolean moved = false;
        try {
            if (tmpFile.exists() && !tmpFile.delete()) {
                throw new IOException("Failed to clear temp file: " + tmpFile);
            }
            builder.writeTo(new FileDataStore(tmpFile));
            verifyOutput(tmpFile, targetOpcodes, dexVer, inClassCount);
            moveAtomically(tmpFile.toPath(), outFile.toPath());
            moved = true;
        } finally {
            if (!moved && tmpFile.exists()) {
                tmpFile.delete();
            }
        }

        System.out.println(
            "REMAPPED_DEX in=" + inFile.length()
                + " out=" + outFile.length()
                + " classes=" + inClassCount
                + " fieldRewrites=" + fieldRewrites
                + " methodRewrites=" + methodRewrites
                + " resRewrites=" + resRewrites
                + " strRewrites=" + strRewrites);
    }

    private void seedKnownInheritance() {
        putSuperIfAbsent(
            "Lcom/custom/gboard/CustomStudioPrimeKeyboard;",
            "Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;");
        putSuperIfAbsent(
            "Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;",
            "Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;");
        putSuperIfAbsent(
            "Lcom/custom/gboard/CustomStudioJapanesePrimeKeyboard;",
            "Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;");
        putSuperIfAbsent(
            "Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;",
            "Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;");
        putSuperIfAbsent(
            "Lcom/custom/gboard/CustomStudioNumberModePrimeKeyboard;",
            "Lcom/custom/gboard/CustomStudioPrimeKeyboard;");
        putSuperIfAbsent(
            "Lcom/custom/gboard/CustomDynamicPrimeKeyboard;",
            "Lcom/google/android/apps/inputmethod/latin/keyboard/LatinPrimeKeyboard;");
        putSuperIfAbsent(
            "Lcom/google/android/libraries/inputmethod/keyboard/impl/Keyboard;",
            "Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;");
        putSuperIfAbsent(
            "Lcom/google/android/libraries/inputmethod/keyboard/impl/AbstractKeyboard;",
            "Ljava/lang/Object;");
        putSuperIfAbsent("Laecr;", "Laeby;");
        putSuperIfAbsent("Lamzc;", "Lamyn;");
        putSuperIfAbsent("Lamzm;", "Lamyn;");
    }

    private void putSuperIfAbsent(String sub, String sup) {
        if (!superMap.containsKey(sub)) {
            superMap.put(sub, sup);
        }
    }

    private static DexBackedDexFile loadDex(File file, Opcodes opcodes) throws IOException {
        Opcodes loadOps = opcodes != null ? opcodes : new Opcodes(29, -1);
        MultiDexContainer container = DexFileFactory.loadDexContainer(file, loadOps);
        List<String> names = container.getDexEntryNames();
        if (names.isEmpty()) {
            throw new IOException("No DEX entry found in " + file);
        }
        var entry = container.getEntry(names.get(0));
        return entry.getDexFile();
    }

    private static Opcodes resolveOpcodes(DexBackedDexFile df, int dexVer) {
        if (dexVer > 0) {
            Opcodes ops = df.getDefaultOpcodes(dexVer);
            if (ops != null && ops.api > 0) {
                return ops;
            }
        }
        if (dexVer == 35) return new Opcodes(21, -1);
        if (dexVer == 37) return new Opcodes(24, -1);
        if (dexVer == 38) return new Opcodes(27, -1);
        if (dexVer == 39) return new Opcodes(29, -1);
        if (dexVer == 40) return new Opcodes(34, -1);
        if (dexVer == 41) return new Opcodes(35, -1);
        return new Opcodes(28, -1);
    }

    private static void moveAtomically(Path src, Path dst) throws IOException {
        try {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private String remapType(String desc) {
        if (desc == null || desc.isEmpty()) {
            return desc;
        }
        int dims = 0;
        while (dims < desc.length() && desc.charAt(dims) == '[') {
            dims++;
        }
        String elem = dims == 0 ? desc : desc.substring(dims);
        String mapped = classMap.get(elem);
        if (mapped == null || mapped.equals(elem)) {
            return desc;
        }
        if (dims == 0) {
            return mapped;
        }
        StringBuilder sb = new StringBuilder(dims + mapped.length());
        for (int i = 0; i < dims; i++) {
            sb.append('[');
        }
        sb.append(mapped);
        return sb.toString();
    }

    private String elementType(String desc) {
        if (desc == null) return null;
        int dims = 0;
        while (dims < desc.length() && desc.charAt(dims) == '[') {
            dims++;
        }
        return dims == 0 ? desc : desc.substring(dims);
    }

    private static boolean isStdlibClass(String desc) {
        return desc.startsWith("Ljava/")
            || desc.startsWith("Ljavax/")
            || desc.startsWith("Landroid/")
            || desc.startsWith("Landroidx/")
            || desc.startsWith("Ldalvik/");
    }

    private String resolveFieldName(String oldOwner, String oldName, String oldType) {
        if (oldOwner == null || oldName == null || oldType == null) {
            return oldName;
        }
        String exact = fieldMap.get(fieldKey(oldOwner, oldName, oldType));
        if (exact != null) {
            return exact;
        }
        if (oldOwner.startsWith("[") || isStdlibClass(oldOwner)) {
            return oldName;
        }
        Set<String> visitedSupers = new LinkedHashSet<>();
        String cur = superMap.get(oldOwner);
        while (cur != null && visitedSupers.add(cur)) {
            if (isStdlibClass(cur)) {
                break;
            }
            String hit = fieldMap.get(fieldKey(cur, oldName, oldType));
            if (hit != null) {
                return hit;
            }
            cur = superMap.get(cur);
        }
        Deque<String> ifaceQueue = new ArrayDeque<>();
        Set<String> visitedIfaces = new HashSet<>();
        enqueueIfaces(oldOwner, ifaceQueue, visitedIfaces);
        for (String sup : visitedSupers) {
            enqueueIfaces(sup, ifaceQueue, visitedIfaces);
        }
        while (!ifaceQueue.isEmpty()) {
            String iface = ifaceQueue.removeFirst();
            if (isStdlibClass(iface)) {
                continue;
            }
            String hit = fieldMap.get(fieldKey(iface, oldName, oldType));
            if (hit != null) {
                return hit;
            }
            enqueueIfaces(iface, ifaceQueue, visitedIfaces);
        }
        return oldName;
    }

    private String resolveMethodName(String oldOwner, String oldName, String oldSig, boolean allowHierarchyWalk) {
        if (oldOwner == null || oldName == null || oldSig == null) {
            return oldName;
        }
        if ("<init>".equals(oldName) || "<clinit>".equals(oldName)) {
            return oldName;
        }
        String key = methodKey(oldOwner, oldName, oldSig);
        String exact = methodMap.get(key);
        if (exact != null) {
            return exact;
        }
        if (!allowHierarchyWalk || oldOwner.startsWith("[") || isStdlibClass(oldOwner)) {
            return oldName;
        }
        if (directNonVirtualMethods.contains(key)) {
            return oldName;
        }
        Set<String> visitedSupers = new LinkedHashSet<>();
        String cur = superMap.get(oldOwner);
        while (cur != null && visitedSupers.add(cur)) {
            if (isStdlibClass(cur)) {
                break;
            }
            String hit = methodMap.get(methodKey(cur, oldName, oldSig));
            if (hit != null) {
                return hit;
            }
            cur = superMap.get(cur);
        }
        Deque<String> ifaceQueue = new ArrayDeque<>();
        Set<String> visitedIfaces = new HashSet<>();
        enqueueIfaces(oldOwner, ifaceQueue, visitedIfaces);
        for (String sup : visitedSupers) {
            enqueueIfaces(sup, ifaceQueue, visitedIfaces);
        }
        while (!ifaceQueue.isEmpty()) {
            String iface = ifaceQueue.removeFirst();
            if (isStdlibClass(iface)) {
                continue;
            }
            String hit = methodMap.get(methodKey(iface, oldName, oldSig));
            if (hit != null) {
                return hit;
            }
            enqueueIfaces(iface, ifaceQueue, visitedIfaces);
        }
        return oldName;
    }

    private void enqueueIfaces(String type, Deque<String> queue, Set<String> visited) {
        List<String> ifaces = ifaceMap.get(type);
        if (ifaces == null) {
            return;
        }
        for (String iface : ifaces) {
            if (visited.add(iface)) {
                queue.addLast(iface);
            }
        }
    }

    private void rewriteClassDef(DexBuilder builder, ClassDef cd) {
        String oldClass = cd.getType();
        String newClass = remapType(oldClass);
        String newSuper = cd.getSuperclass() != null ? remapType(cd.getSuperclass()) : null;

        ArrayList<String> newIfaces = new ArrayList<>();
        List<?> ifaces = cd.getInterfaces();
        if (ifaces != null) {
            for (Object iface : ifaces) {
                newIfaces.add(remapType((String) iface));
            }
        }

        ImmutableSet classAnnotations = rewriteAnnotations(cd.getAnnotations());
        ArrayList<BuilderField> fields = new ArrayList<>();
        for (Object fObj : cd.getStaticFields()) {
            fields.add(rewriteField(builder, oldClass, (Field) fObj));
        }
        for (Object fObj : cd.getInstanceFields()) {
            fields.add(rewriteField(builder, oldClass, (Field) fObj));
        }
        ArrayList<BuilderMethod> methods = new ArrayList<>();
        for (Object mObj : cd.getDirectMethods()) {
            Method m = (Method) mObj;
            boolean allowWalk = (m.getAccessFlags() & (ACC_PRIVATE | ACC_STATIC)) == 0;
            methods.add(rewriteMethod(builder, oldClass, m, allowWalk));
        }
        for (Object mObj : cd.getVirtualMethods()) {
            methods.add(rewriteMethod(builder, oldClass, (Method) mObj, true));
        }

        builder.internClassDef(
            newClass,
            cd.getAccessFlags(),
            newSuper,
            newIfaces,
            cd.getSourceFile(),
            classAnnotations,
            fields,
            methods);
    }

    private BuilderField rewriteField(DexBuilder builder, String oldClass, Field f) {
        String oldName = f.getName();
        String oldType = f.getType();
        String newName = resolveFieldName(oldClass, oldName, oldType);
        if (!newName.equals(oldName)) {
            fieldRewrites++;
        }
        String newType = remapType(oldType);
        ImmutableEncodedValue initVal = f.getInitialValue() != null ? rewriteEncodedValue(f.getInitialValue()) : null;
        ImmutableSet annotations = rewriteAnnotations(f.getAnnotations());
        ImmutableSet hidden = rewriteHiddenApi(f.getHiddenApiRestrictions());
        return builder.internField(
            remapType(oldClass),
            newName,
            newType,
            f.getAccessFlags(),
            initVal,
            annotations,
            hidden);
    }

    private BuilderMethod rewriteMethod(DexBuilder builder, String oldClass, Method m, boolean allowHierarchyWalk) {
        String oldName = m.getName();
        List<?> oldParams = m.getParameters();
        String oldRet = m.getReturnType();
        String oldSig = methodSig(oldParams, oldRet);
        String newName = resolveMethodName(oldClass, oldName, oldSig, allowHierarchyWalk);
        if (!newName.equals(oldName)) {
            methodRewrites++;
        }

        ArrayList<ImmutableMethodParameter> newParams = new ArrayList<>();
        if (oldParams != null) {
            for (Object pObj : oldParams) {
                BaseMethodParameter p = (BaseMethodParameter) pObj;
                newParams.add(new ImmutableMethodParameter(
                    remapType(p.getType()),
                    p.getName(),
                    rewriteAnnotations(p.getAnnotations())));
            }
        }
        String newRet = remapType(oldRet);
        ImmutableSet annotations = rewriteAnnotations(m.getAnnotations());
        ImmutableSet hidden = rewriteHiddenApi(m.getHiddenApiRestrictions());
        MutableMethodImplementation newImpl = m.getImplementation() != null
            ? rewriteImplementation(builder, oldClass, m.getImplementation())
            : null;

        return builder.internMethod(
            remapType(oldClass),
            newName,
            newParams,
            newRet,
            m.getAccessFlags(),
            annotations,
            hidden,
            newImpl);
    }

    @SuppressWarnings("unchecked")
    private MutableMethodImplementation rewriteImplementation(
        DexBuilder builder,
        String oldClass,
        MethodImplementation impl
    ) {
        List<Instruction> insns = new ArrayList<>();
        int totalCodeUnits = 0;
        for (Object obj : impl.getInstructions()) {
            Instruction insn = (Instruction) obj;
            insns.add(insn);
            totalCodeUnits += insn.getCodeUnits();
        }

        int[] codeAddressToIndex = new int[totalCodeUnits + 1];
        Arrays.fill(codeAddressToIndex, -1);
        int addr = 0;
        for (int idx = 0; idx < insns.size(); idx++) {
            codeAddressToIndex[addr] = idx;
            addr += insns.get(idx).getCodeUnits();
        }
        codeAddressToIndex[totalCodeUnits] = insns.size();

        MutableMethodImplementation mmi = new MutableMethodImplementation(impl.getRegisterCount());
        mmi.instructionList.clear();
        addr = 0;
        for (int idx = 0; idx < insns.size(); idx++) {
            mmi.instructionList.add(new MethodLocation(null, addr, idx));
            addr += insns.get(idx).getCodeUnits();
        }
        mmi.instructionList.add(new MethodLocation(null, addr, insns.size()));

        Map<Integer, Integer> classResMap = resMap.get(oldClass);
        Map<String, String> classStrMap = strMap.get(oldClass);

        // Pass 1: convert every instruction while all original codeAddresses are intact.
        // (replaceInstruction recomputes subsequent locations' codeAddresses from instruction.getCodeUnits(),
        // which would zero out unconverted null slots if interleaved.)
        for (int idx = 0; idx < insns.size(); idx++) {
            MethodLocation loc = (MethodLocation) mmi.instructionList.get(idx);
            mmi.convertAndSetInstruction(loc, codeAddressToIndex, insns.get(idx));
        }

        // Pass 2: apply FF/R/S/reference rewrites and intern every Reference via DexBuilder.
        Map<Integer, String> flattenedRegAlias = flattenedOuterFields.isEmpty() ? null : new HashMap<>();
        for (int idx = 0; idx < insns.size(); idx++) {
            Instruction orig = insns.get(idx);
            BuilderInstruction replacement = maybeRewriteInstruction(
                builder, insns, codeAddressToIndex, idx, orig, classResMap, classStrMap, flattenedRegAlias);
            if (replacement != null) {
                mmi.replaceInstruction(idx, replacement);
            }
        }

        for (Object tbObj : impl.getTryBlocks()) {
            BaseTryBlock tb = (BaseTryBlock) tbObj;
            int startAddr = tb.getStartCodeAddress();
            int endAddr = startAddr + tb.getCodeUnitCount();
            for (Object ehObj : tb.getExceptionHandlers()) {
                ExceptionHandler eh = (ExceptionHandler) ehObj;
                String exType = eh.getExceptionType();
                if (exType == null) {
                    mmi.tryBlocks.add(new BuilderTryBlock(
                        mmi.newLabel(codeAddressToIndex, startAddr),
                        mmi.newLabel(codeAddressToIndex, endAddr),
                        mmi.newLabel(codeAddressToIndex, eh.getHandlerCodeAddress())));
                } else {
                    TypeReference internedEx = (TypeReference) builder.internReference(new ImmutableTypeReference(remapType(exType)));
                    mmi.tryBlocks.add(new BuilderTryBlock(
                        mmi.newLabel(codeAddressToIndex, startAddr),
                        mmi.newLabel(codeAddressToIndex, endAddr),
                        internedEx,
                        mmi.newLabel(codeAddressToIndex, eh.getHandlerCodeAddress())));
                }
            }
        }

        Iterable<?> debugItems = impl.getDebugItems();
        if (debugItems != null) {
            for (Object diObj : debugItems) {
                DebugItem di = (DebugItem) diObj;
                int diAddr = di.getCodeAddress();
                if (diAddr < 0 || diAddr >= codeAddressToIndex.length) {
                    continue;
                }
                int idx = MutableMethodImplementation.mapCodeAddressToIndex(codeAddressToIndex, diAddr);
                if (idx < 0 || idx >= mmi.instructionList.size()) {
                    continue;
                }
                BuilderDebugItem bdi = rewriteDebugItem(builder, di);
                if (bdi != null) {
                    MethodLocation loc = (MethodLocation) mmi.instructionList.get(idx);
                    ((Collection<BuilderDebugItem>) (Object) loc.getDebugItems()).add(bdi);
                }
            }
        }

        return mmi;
    }

    private BuilderInstruction maybeRewriteInstruction(
        DexBuilder builder,
        List<Instruction> insns,
        int[] codeAddressToIndex,
        int idx,
        Instruction orig,
        Map<Integer, Integer> classResMap,
        Map<String, String> classStrMap,
        Map<Integer, String> flattenedRegAlias
    ) {
        Opcode op = orig.getOpcode();
        String mnemonic = op.name;

        // 0. Flattened-field (FF) rewrites:
        //    iget-object vA, vB, outer->f:nested  ==>  move-object vA, vB (aliasing vA -> outer)
        //    iget* vD, vA, nested->nf:nt          ==>  iget* vD, vA, outer->target:remapped(nt)
        if (flattenedRegAlias != null) {
            if (op == OP_IGET_OBJECT && orig instanceof Instruction22c) {
                Instruction22c i22c = (Instruction22c) orig;
                Reference ref = i22c.getReference();
                if (ref instanceof FieldReference) {
                    FieldReference fr = (FieldReference) ref;
                    if (flattenedOuterFields.contains(fieldKey(fr.getDefiningClass(), fr.getName(), fr.getType()))) {
                        int regA = i22c.getRegisterA();
                        int regB = i22c.getRegisterB();
                        flattenedRegAlias.put(regA, fr.getDefiningClass());
                        fieldRewrites++;
                        return makeMoveObjectInstruction(regA, regB);
                    }
                }
            }
            if (mnemonic.startsWith("iget") && orig instanceof Instruction22c) {
                Instruction22c i22c = (Instruction22c) orig;
                Reference ref = i22c.getReference();
                if (ref instanceof FieldReference) {
                    FieldReference fr = (FieldReference) ref;
                    FlattenedFieldTarget target = flattenedMemberMap.get(
                        fieldKey(fr.getDefiningClass(), fr.getName(), fr.getType()));
                    if (target != null) {
                        int regA = i22c.getRegisterA();
                        int regB = i22c.getRegisterB();
                        if (target.outerOwner.equals(flattenedRegAlias.get(regB))) {
                            flattenedRegAlias.remove(regA);
                            if (isWideWriteMnemonic(mnemonic)) {
                                flattenedRegAlias.remove(regA + 1);
                            }
                            FieldReference newFr = new ImmutableFieldReference(
                                remapType(target.outerOwner),
                                target.targetOuterFieldName,
                                remapType(fr.getType()));
                            Reference internedFr = builder.internReference((BaseReference) newFr);
                            fieldRewrites++;
                            return new BuilderInstruction22c(op, regA, regB, internedFr);
                        }
                    }
                }
            }
            // Keep flattened register alias state accurate across moves and writes.
            if (op == OP_MOVE_OBJECT || op == OP_MOVE_OBJECT_FROM16 || op == OP_MOVE_OBJECT_16) {
                TwoRegisterInstruction tri = (TwoRegisterInstruction) orig;
                int dst = tri.getRegisterA();
                int src = tri.getRegisterB();
                String aliased = flattenedRegAlias.get(src);
                if (aliased != null) {
                    flattenedRegAlias.put(dst, aliased);
                } else {
                    flattenedRegAlias.remove(dst);
                }
            } else if (op != OP_CHECK_CAST && writesRegisterA(mnemonic) && orig instanceof OneRegisterInstruction) {
                int dst = ((OneRegisterInstruction) orig).getRegisterA();
                flattenedRegAlias.remove(dst);
                if (isWideWriteMnemonic(mnemonic)) {
                    flattenedRegAlias.remove(dst + 1);
                }
            }
        }

        // 1. Class-scoped R rules (const / const/4 / const/16 / const/high16)
        if (classResMap != null && isConstIntOpcode(op)) {
            int oldLit = ((NarrowLiteralInstruction) orig).getNarrowLiteral();
            Integer newLit = classResMap.get(oldLit);
            if (newLit != null && newLit.intValue() != oldLit) {
                resRewrites++;
                int regA = ((OneRegisterInstruction) orig).getRegisterA();
                return makeConstIntInstruction(op, regA, newLit.intValue());
            }
            return null;
        }

        // 2. Class-scoped S rules (const-string / const-string/jumbo feeding Class.getDeclaredField)
        if (classStrMap != null && (op == Opcode.CONST_STRING || op == Opcode.CONST_STRING_JUMBO)) {
            Reference ref = ((ReferenceInstruction) orig).getReference();
            if (ref instanceof BaseStringReference) {
                String oldLit = ((BaseStringReference) ref).getString();
                String newLit = classStrMap.get(oldLit);
                if (newLit != null && !newLit.equals(oldLit)) {
                    int strReg = ((OneRegisterInstruction) orig).getRegisterA();
                    if (feedsGetDeclaredField(insns, codeAddressToIndex, idx, strReg)) {
                        strRewrites++;
                        Reference internedStr = builder.internReference(new ImmutableStringReference(newLit));
                        if (op == Opcode.CONST_STRING_JUMBO) {
                            return new BuilderInstruction31c(op, strReg, internedStr);
                        }
                        return new BuilderInstruction21c(op, strReg, internedStr);
                    }
                }
            }
        }

        // 3. Reference-bearing instructions: remap AND intern every Reference for DexBuilder/InstructionWriter.
        if (orig instanceof ReferenceInstruction) {
            ReferenceInstruction ri = (ReferenceInstruction) orig;
            Reference newRef1 = builder.internReference((BaseReference) remapReference(ri.getReference()));

            if (orig instanceof DualReferenceInstruction) {
                DualReferenceInstruction dri = (DualReferenceInstruction) orig;
                Reference newRef2 = builder.internReference((BaseReference) remapReference(dri.getReference2()));
                if (orig instanceof Instruction45cc) {
                    Instruction45cc i = (Instruction45cc) orig;
                    return new BuilderInstruction45cc(
                        op, i.getRegisterCount(),
                        i.getRegisterC(), i.getRegisterD(), i.getRegisterE(), i.getRegisterF(), i.getRegisterG(),
                        newRef1, newRef2);
                }
                if (orig instanceof Instruction4rcc) {
                    Instruction4rcc i = (Instruction4rcc) orig;
                    return new BuilderInstruction4rcc(
                        op, i.getStartRegister(), i.getRegisterCount(),
                        (BuilderMethodReference) newRef1, (BuilderMethodProtoReference) newRef2);
                }
                throw new IllegalStateException("Unsupported DualReferenceInstruction format: " + orig.getClass().getName());
            }

            if (orig instanceof Instruction21c) {
                Instruction21c i = (Instruction21c) orig;
                return new BuilderInstruction21c(op, i.getRegisterA(), newRef1);
            }
            if (orig instanceof Instruction31c) {
                Instruction31c i = (Instruction31c) orig;
                return new BuilderInstruction31c(op, i.getRegisterA(), newRef1);
            }
            if (orig instanceof Instruction22c) {
                Instruction22c i = (Instruction22c) orig;
                return new BuilderInstruction22c(op, i.getRegisterA(), i.getRegisterB(), newRef1);
            }
            if (orig instanceof Instruction35c) {
                Instruction35c i = (Instruction35c) orig;
                return new BuilderInstruction35c(
                    op, i.getRegisterCount(),
                    i.getRegisterC(), i.getRegisterD(), i.getRegisterE(), i.getRegisterF(), i.getRegisterG(),
                    newRef1);
            }
            if (orig instanceof Instruction3rc) {
                Instruction3rc i = (Instruction3rc) orig;
                return new BuilderInstruction3rc(op, i.getStartRegister(), i.getRegisterCount(), newRef1);
            }
            if (orig instanceof Instruction20bc) {
                Instruction20bc i = (Instruction20bc) orig;
                return new BuilderInstruction20bc(op, i.getVerificationError(), newRef1);
            }
            throw new IllegalStateException("Unsupported ReferenceInstruction format: " + orig.getClass().getName());
        }

        return null;
    }

    private static BuilderInstruction makeMoveObjectInstruction(int regA, int regB) {
        if (regA < 16 && regB < 16) {
            return new BuilderInstruction12x(OP_MOVE_OBJECT, regA, regB);
        }
        if (regA < 256) {
            return new BuilderInstruction22x(OP_MOVE_OBJECT_FROM16, regA, regB);
        }
        return new BuilderInstruction32x(OP_MOVE_OBJECT_16, regA, regB);
    }

    private static boolean isConstIntOpcode(Opcode op) {
        return op == OP_CONST
            || op == OP_CONST_4
            || op == OP_CONST_16
            || op == OP_CONST_HIGH16;
    }

    private static BuilderInstruction makeConstIntInstruction(Opcode op, int regA, int val) {
        if (op == OP_CONST_4 && val >= -8 && val <= 7) {
            return new BuilderInstruction11n(OP_CONST_4, regA, val);
        }
        if (op == OP_CONST_16 && val >= -32768 && val <= 32767) {
            return new BuilderInstruction21s(OP_CONST_16, regA, val);
        }
        if (op == OP_CONST_HIGH16 && (val & 0xFFFF) == 0) {
            return new BuilderInstruction21ih(OP_CONST_HIGH16, regA, val);
        }
        return new BuilderInstruction31i(OP_CONST, regA, val);
    }

    private boolean feedsGetDeclaredField(
        List<Instruction> insns,
        int[] codeAddressToIndex,
        int startIdx,
        int strReg
    ) {
        Set<Integer> aliases = new HashSet<>();
        aliases.add(strReg);
        Set<Integer> visited = new HashSet<>();

        int[] startAddr = buildStartAddresses(insns);
        int idx = startIdx + 1;
        for (int step = 0; step < MAX_GET_FIELD_TRACE_STEPS && idx >= 0 && idx < insns.size(); step++) {
            if (!visited.add(idx)) {
                return false;
            }
            Instruction insn = insns.get(idx);
            Opcode op = insn.getOpcode();
            String mnemonic = op.name;

            if (op == OP_GOTO || op == Opcode.GOTO_16 || op == Opcode.GOTO_32) {
                int targetAddr = startAddr[idx] + ((OffsetInstruction) insn).getCodeOffset();
                if (targetAddr < 0 || targetAddr >= codeAddressToIndex.length) {
                    return false;
                }
                idx = MutableMethodImplementation.mapCodeAddressToIndex(codeAddressToIndex, targetAddr);
                continue;
            }

            if (op == OP_INVOKE_VIRTUAL || op == OP_INVOKE_VIRTUAL_RANGE) {
                Reference ref = ((ReferenceInstruction) insn).getReference();
                if (ref instanceof MethodReference && isClassGetDeclaredField((MethodReference) ref)) {
                    int argReg = -1;
                    if (insn instanceof FiveRegisterInstruction) {
                        FiveRegisterInstruction fri = (FiveRegisterInstruction) insn;
                        if (fri.getRegisterCount() >= 2) {
                            argReg = fri.getRegisterD();
                        }
                    } else if (insn instanceof RegisterRangeInstruction) {
                        RegisterRangeInstruction rri = (RegisterRangeInstruction) insn;
                        if (rri.getRegisterCount() >= 2) {
                            argReg = rri.getStartRegister() + 1;
                        }
                    }
                    if (argReg >= 0 && aliases.contains(argReg)) {
                        return true;
                    }
                }
            }

            if (mnemonic.startsWith("return") || op == OP_THROW) {
                return false;
            }

            if (op == OP_MOVE_OBJECT || op == OP_MOVE_OBJECT_FROM16 || op == OP_MOVE_OBJECT_16) {
                TwoRegisterInstruction tri = (TwoRegisterInstruction) insn;
                int dst = tri.getRegisterA();
                int src = tri.getRegisterB();
                if (aliases.contains(src)) {
                    aliases.add(dst);
                } else {
                    aliases.remove(dst);
                }
            } else if (op != OP_CHECK_CAST && writesRegisterA(mnemonic) && insn instanceof OneRegisterInstruction) {
                int dst = ((OneRegisterInstruction) insn).getRegisterA();
                aliases.remove(dst);
                if (isWideWriteMnemonic(mnemonic)) {
                    aliases.remove(dst + 1);
                }
            }

            if (aliases.isEmpty()) {
                return false;
            }
            idx++;
        }
        return false;
    }

    private static int[] buildStartAddresses(List<Instruction> insns) {
        int[] addrs = new int[insns.size()];
        int addr = 0;
        for (int i = 0; i < insns.size(); i++) {
            addrs[i] = addr;
            addr += insns.get(i).getCodeUnits();
        }
        return addrs;
    }

    private static boolean isClassGetDeclaredField(MethodReference mr) {
        if (!"Ljava/lang/Class;".equals(mr.getDefiningClass())) {
            return false;
        }
        if (!"getDeclaredField".equals(mr.getName())) {
            return false;
        }
        if (!"Ljava/lang/reflect/Field;".equals(mr.getReturnType())) {
            return false;
        }
        List<?> params = mr.getParameterTypes();
        return params != null && params.size() == 1 && "Ljava/lang/String;".equals(String.valueOf(params.get(0)));
    }

    private static boolean writesRegisterA(String mnemonic) {
        return mnemonic.startsWith("move")
            || mnemonic.startsWith("const")
            || mnemonic.startsWith("new-")
            || mnemonic.startsWith("sget")
            || mnemonic.startsWith("iget")
            || mnemonic.startsWith("aget")
            || mnemonic.startsWith("instance-of")
            || mnemonic.startsWith("array-length")
            || mnemonic.startsWith("neg-")
            || mnemonic.startsWith("not-")
            || mnemonic.startsWith("int-to-")
            || mnemonic.startsWith("long-to-")
            || mnemonic.startsWith("float-to-")
            || mnemonic.startsWith("double-to-")
            || mnemonic.startsWith("add-")
            || mnemonic.startsWith("sub-")
            || mnemonic.startsWith("mul-")
            || mnemonic.startsWith("div-")
            || mnemonic.startsWith("rem-")
            || mnemonic.startsWith("and-")
            || mnemonic.startsWith("or-")
            || mnemonic.startsWith("xor-")
            || mnemonic.startsWith("shl-")
            || mnemonic.startsWith("shr-")
            || mnemonic.startsWith("ushr-")
            || mnemonic.startsWith("cmp");
    }

    private static boolean isWideWriteMnemonic(String mnemonic) {
        return mnemonic.contains("-wide")
            || mnemonic.endsWith("-long")
            || mnemonic.endsWith("-double")
            || mnemonic.endsWith("-to-long")
            || mnemonic.endsWith("-to-double");
    }

    private Reference remapReference(Reference ref) {
        if (ref == null) {
            return null;
        }
        if (ref instanceof TypeReference) {
            String oldType = ((TypeReference) ref).getType();
            String newType = remapType(oldType);
            return newType.equals(oldType) ? ref : new ImmutableTypeReference(newType);
        }
        if (ref instanceof FieldReference) {
            return remapFieldRef((FieldReference) ref);
        }
        if (ref instanceof MethodReference) {
            return remapMethodRef((MethodReference) ref);
        }
        if (ref instanceof BaseMethodProtoReference) {
            return remapProtoRef((BaseMethodProtoReference) ref);
        }
        if (ref instanceof MethodHandleReference) {
            return remapMethodHandleRef((MethodHandleReference) ref);
        }
        if (ref instanceof BaseCallSiteReference) {
            return remapCallSiteRef((BaseCallSiteReference) ref);
        }
        return ref;
    }

    private FieldReference remapFieldRef(FieldReference fr) {
        String oldOwner = fr.getDefiningClass();
        String oldName = fr.getName();
        String oldType = fr.getType();
        String newOwner = remapType(oldOwner);
        String newName = resolveFieldName(oldOwner, oldName, oldType);
        String newType = remapType(oldType);
        if (!newName.equals(oldName)) {
            fieldRewrites++;
        }
        if (newOwner.equals(oldOwner) && newName.equals(oldName) && newType.equals(oldType)) {
            return fr;
        }
        return new ImmutableFieldReference(newOwner, newName, newType);
    }

    private MethodReference remapMethodRef(MethodReference mr) {
        String oldOwner = mr.getDefiningClass();
        String oldName = mr.getName();
        List<?> oldParams = mr.getParameterTypes();
        String oldRet = mr.getReturnType();
        String oldSig = methodSig(oldParams, oldRet);
        String newOwner = remapType(oldOwner);
        String newName = resolveMethodName(oldOwner, oldName, oldSig, true);
        String newRet = remapType(oldRet);
        boolean changed = !newOwner.equals(oldOwner) || !newName.equals(oldName) || !newRet.equals(oldRet);
        List<String> newParams = new ArrayList<>(oldParams != null ? oldParams.size() : 0);
        if (oldParams != null) {
            for (Object p : oldParams) {
                String op = String.valueOf(p);
                String np = remapType(op);
                if (!np.equals(op)) {
                    changed = true;
                }
                newParams.add(np);
            }
        }
        if (!newName.equals(oldName)) {
            methodRewrites++;
        }
        if (!changed) {
            return mr;
        }
        return new ImmutableMethodReference(newOwner, newName, newParams, newRet);
    }

    private BaseMethodProtoReference remapProtoRef(BaseMethodProtoReference pr) {
        List<?> oldParams = pr.getParameterTypes();
        String oldRet = pr.getReturnType();
        String newRet = remapType(oldRet);
        boolean changed = !newRet.equals(oldRet);
        List<String> newParams = new ArrayList<>(oldParams != null ? oldParams.size() : 0);
        if (oldParams != null) {
            for (Object p : oldParams) {
                String op = String.valueOf(p);
                String np = remapType(op);
                if (!np.equals(op)) {
                    changed = true;
                }
                newParams.add(np);
            }
        }
        if (!changed) {
            return pr;
        }
        return new ImmutableMethodProtoReference(newRet, newParams);
    }

    private MethodHandleReference remapMethodHandleRef(MethodHandleReference mh) {
        Reference oldMember = mh.getMemberReference();
        Reference newMember = remapReference(oldMember);
        if (newMember == oldMember) {
            return mh;
        }
        ImmutableReference immMember;
        if (newMember instanceof ImmutableReference) {
            immMember = (ImmutableReference) newMember;
        } else if (newMember instanceof FieldReference) {
            immMember = ImmutableFieldReference.of((FieldReference) newMember);
        } else if (newMember instanceof MethodReference) {
            immMember = ImmutableMethodReference.of((MethodReference) newMember);
        } else {
            throw new IllegalStateException("Unsupported MethodHandle member ref: " + newMember.getClass().getName());
        }
        return new ImmutableMethodHandleReference(mh.getMethodHandleType(), immMember);
    }

    private BaseCallSiteReference remapCallSiteRef(BaseCallSiteReference cs) {
        MethodHandleReference oldMh = cs.getMethodHandle();
        MethodHandleReference newMh = remapMethodHandleRef(oldMh);
        BaseMethodProtoReference oldProto = cs.getMethodProto();
        BaseMethodProtoReference newProto = remapProtoRef(oldProto);
        List<?> oldExtra = cs.getExtraArguments();
        boolean changed = newMh != oldMh || newProto != oldProto;
        List<ImmutableEncodedValue> newExtra = new ArrayList<>(oldExtra != null ? oldExtra.size() : 0);
        if (oldExtra != null) {
            for (Object evObj : oldExtra) {
                EncodedValue oldEv = (EncodedValue) evObj;
                ImmutableEncodedValue newEv = rewriteEncodedValue(oldEv);
                newExtra.add(newEv);
                if (!oldEv.equals(newEv)) {
                    changed = true;
                }
            }
        }
        if (!changed) {
            return cs;
        }
        ImmutableMethodHandleReference immMh = newMh instanceof ImmutableMethodHandleReference
            ? (ImmutableMethodHandleReference) newMh
            : ImmutableMethodHandleReference.of(newMh);
        ImmutableMethodProtoReference immProto = newProto instanceof ImmutableMethodProtoReference
            ? (ImmutableMethodProtoReference) newProto
            : new ImmutableMethodProtoReference(newProto.getReturnType(), new ArrayList<>(newProto.getParameterTypes()));
        return new ImmutableCallSiteReference(cs.getName(), immMh, cs.getMethodName(), immProto, newExtra);
    }

    private ImmutableSet rewriteAnnotations(Set<?> annotations) {
        if (annotations == null || annotations.isEmpty()) {
            return ImmutableSet.copyOf(new ArrayList<ImmutableAnnotation>());
        }
        List<ImmutableAnnotation> out = new ArrayList<>(annotations.size());
        for (Object obj : annotations) {
            Annotation a = (Annotation) obj;
            String oldType = a.getType();
            String newType = remapType(oldType);
            boolean isDalvikSig = "Ldalvik/annotation/Signature;".equals(oldType);
            Set<?> els = a.getElements();
            List<ImmutableAnnotationElement> newEls = new ArrayList<>(els != null ? els.size() : 0);
            if (els != null) {
                for (Object elObj : els) {
                    BaseAnnotationElement el = (BaseAnnotationElement) elObj;
                    EncodedValue val = el.getValue();
                    ImmutableEncodedValue newVal = (isDalvikSig && "value".equals(el.getName()) && val instanceof ArrayEncodedValue)
                        ? rewriteSignatureAnnotationArray((ArrayEncodedValue) val)
                        : rewriteEncodedValue(val);
                    newEls.add(new ImmutableAnnotationElement(el.getName(), newVal));
                }
            }
            out.add(new ImmutableAnnotation(a.getVisibility(), newType, newEls));
        }
        return ImmutableSet.copyOf(out);
    }

    private ImmutableEncodedValue rewriteSignatureAnnotationArray(ArrayEncodedValue arr) {
        List<?> vals = arr.getValue();
        if (vals == null || vals.isEmpty()) {
            return ImmutableEncodedValueFactory.of(arr);
        }
        StringBuilder full = new StringBuilder();
        List<ImmutableEncodedValue> rewrittenPieces = new ArrayList<>(vals.size());
        boolean allStrings = true;
        boolean pieceChanged = false;
        for (Object o : vals) {
            if (!(o instanceof StringEncodedValue)) {
                allStrings = false;
                break;
            }
            String s = ((StringEncodedValue) o).getValue();
            full.append(s);
            String rs = rewriteSignatureString(s);
            if (!rs.equals(s)) {
                pieceChanged = true;
            }
            rewrittenPieces.add(new ImmutableStringEncodedValue(rs));
        }
        if (!allStrings) {
            return rewriteEncodedValue(arr);
        }
        String joined = full.toString();
        String rewrittenJoined = rewriteSignatureString(joined);
        if (rewrittenJoined.equals(joined)) {
            return ImmutableEncodedValueFactory.of(arr);
        }
        if (pieceChanged) {
            StringBuilder check = new StringBuilder();
            for (ImmutableEncodedValue ev : rewrittenPieces) {
                check.append(((StringEncodedValue) ev).getValue());
            }
            if (check.toString().equals(rewrittenJoined)) {
                return new ImmutableArrayEncodedValue(rewrittenPieces);
            }
        }
        List<ImmutableEncodedValue> single = new ArrayList<>(1);
        single.add(new ImmutableStringEncodedValue(rewrittenJoined));
        return new ImmutableArrayEncodedValue(single);
    }

    private String rewriteSignatureString(String sig) {
        if (sig == null || sig.indexOf('L') < 0 || classMap.isEmpty()) {
            return sig;
        }
        Matcher m = DESC_TOKEN_PATTERN.matcher(sig);
        StringBuffer sb = null;
        while (m.find()) {
            String tok = m.group(0);
            String mapped = classMap.get(tok);
            if (mapped != null && !mapped.equals(tok)) {
                if (sb == null) {
                    sb = new StringBuffer(sig.length() + 16);
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(mapped));
            }
        }
        if (sb == null) {
            return sig;
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private ImmutableEncodedValue rewriteEncodedValue(EncodedValue ev) {
        if (ev == null) {
            return null;
        }
        if (ev instanceof TypeEncodedValue) {
            String oldT = ((TypeEncodedValue) ev).getValue();
            return new ImmutableTypeEncodedValue(remapType(oldT));
        }
        if (ev instanceof FieldEncodedValue) {
            FieldReference fr = remapFieldRef(((FieldEncodedValue) ev).getValue());
            return new ImmutableFieldEncodedValue(ImmutableFieldReference.of(fr));
        }
        if (ev instanceof EnumEncodedValue) {
            FieldReference fr = remapFieldRef(((EnumEncodedValue) ev).getValue());
            return new ImmutableEnumEncodedValue(ImmutableFieldReference.of(fr));
        }
        if (ev instanceof MethodEncodedValue) {
            MethodReference mr = remapMethodRef(((MethodEncodedValue) ev).getValue());
            return new ImmutableMethodEncodedValue(ImmutableMethodReference.of(mr));
        }
        if (ev instanceof MethodHandleEncodedValue) {
            MethodHandleReference mh = remapMethodHandleRef(((MethodHandleEncodedValue) ev).getValue());
            return new ImmutableMethodHandleEncodedValue(ImmutableMethodHandleReference.of(mh));
        }
        if (ev instanceof MethodTypeEncodedValue) {
            BaseMethodProtoReference pr = remapProtoRef(((MethodTypeEncodedValue) ev).getValue());
            ImmutableMethodProtoReference imm = pr instanceof ImmutableMethodProtoReference
                ? (ImmutableMethodProtoReference) pr
                : new ImmutableMethodProtoReference(pr.getReturnType(), new ArrayList<>(pr.getParameterTypes()));
            return new ImmutableMethodTypeEncodedValue(imm);
        }
        if (ev instanceof AnnotationEncodedValue) {
            AnnotationEncodedValue aev = (AnnotationEncodedValue) ev;
            String newType = remapType(aev.getType());
            Set<?> els = aev.getElements();
            List<ImmutableAnnotationElement> newEls = new ArrayList<>(els != null ? els.size() : 0);
            if (els != null) {
                for (Object elObj : els) {
                    BaseAnnotationElement el = (BaseAnnotationElement) elObj;
                    newEls.add(new ImmutableAnnotationElement(el.getName(), rewriteEncodedValue(el.getValue())));
                }
            }
            return new ImmutableAnnotationEncodedValue(newType, newEls);
        }
        if (ev instanceof ArrayEncodedValue) {
            List<?> vals = ((ArrayEncodedValue) ev).getValue();
            List<ImmutableEncodedValue> out = new ArrayList<>(vals != null ? vals.size() : 0);
            if (vals != null) {
                for (Object o : vals) {
                    out.add(rewriteEncodedValue((EncodedValue) o));
                }
            }
            return new ImmutableArrayEncodedValue(out);
        }
        return ImmutableEncodedValueFactory.of(ev);
    }

    private static ImmutableSet rewriteHiddenApi(Set<?> restrictions) {
        if (restrictions == null || restrictions.isEmpty()) {
            return ImmutableSet.copyOf(new ArrayList<HiddenApiRestriction>());
        }
        List<HiddenApiRestriction> out = new ArrayList<>(restrictions.size());
        for (Object r : restrictions) {
            out.add((HiddenApiRestriction) r);
        }
        return ImmutableSet.copyOf(out);
    }

    private BuilderDebugItem rewriteDebugItem(DexBuilder builder, DebugItem di) {
        if (di instanceof StartLocal) {
            StartLocal sl = (StartLocal) di;
            BaseStringReference nameRef = sl.getNameReference();
            BaseStringReference newNameRef = nameRef == null ? null
                : (BaseStringReference) builder.internReference(new ImmutableStringReference(nameRef.getString()));
            TypeReference tr = sl.getTypeReference();
            TypeReference newTr = tr == null ? null
                : (TypeReference) builder.internReference(new ImmutableTypeReference(remapType(tr.getType())));
            BaseStringReference sigRef = sl.getSignatureReference();
            BaseStringReference newSigRef = sigRef == null ? null
                : (BaseStringReference) builder.internReference(new ImmutableStringReference(rewriteSignatureString(sigRef.getString())));
            return new BuilderStartLocal(sl.getRegister(), newNameRef, newTr, newSigRef);
        }
        if (di instanceof EndLocal) {
            return new BuilderEndLocal(((EndLocal) di).getRegister());
        }
        if (di instanceof RestartLocal) {
            return new BuilderRestartLocal(((RestartLocal) di).getRegister());
        }
        if (di instanceof LineNumber) {
            return new BuilderLineNumber(((LineNumber) di).getLineNumber());
        }
        if (di instanceof PrologueEnd) {
            return new BuilderPrologueEnd();
        }
        if (di instanceof EpilogueBegin) {
            return new BuilderEpilogueBegin();
        }
        if (di instanceof SetSourceFile) {
            BaseStringReference sfRef = ((SetSourceFile) di).getSourceFileReference();
            BaseStringReference newSfRef = sfRef == null ? null
                : (BaseStringReference) builder.internReference(new ImmutableStringReference(sfRef.getString()));
            return new BuilderSetSourceFile(newSfRef);
        }
        return null;
    }

    private void verifyOutput(File outFile, Opcodes expectedOpcodes, int expectedDexVer, int expectedClassCount)
        throws IOException {
        DexBackedDexFile outDex = loadDex(outFile, expectedOpcodes);
        int outVer = HeaderItem.getVersion(outDex.dexBuffer.buf, outDex.dexBuffer.baseOffset);
        if (outVer != expectedDexVer) {
            throw new IllegalStateException(
                "DEX version mismatch: expected " + expectedDexVer + ", got " + outVer);
        }
        long fileLen = outFile.length();
        if (outDex.fileSize != fileLen) {
            throw new IllegalStateException(
                "Invalid DEX file_size header: header=" + outDex.fileSize + " actual=" + fileLen);
        }
        int outClassCount = outDex.classSection.size();
        if (outClassCount != expectedClassCount) {
            throw new IllegalStateException(
                "Class count mismatch: expected " + expectedClassCount + ", got " + outClassCount);
        }

        Set<String> seenClasses = new HashSet<>();
        List<String> dangling = new ArrayList<>();
        for (int i = 0; i < outClassCount; i++) {
            ClassDef cd = (ClassDef) outDex.classSection.get(i);
            String cType = cd.getType();
            if (!seenClasses.add(cType)) {
                throw new IllegalStateException("Duplicate ClassDef in output DEX: " + cType);
            }
            checkTypeNotDangling(cType, "classDef", cType, dangling);
            checkTypeNotDangling(cd.getSuperclass(), "superclass", cType, dangling);
            List<?> ifaces = cd.getInterfaces();
            if (ifaces != null) {
                for (Object iface : ifaces) {
                    checkTypeNotDangling((String) iface, "interface", cType, dangling);
                }
            }
            checkAnnotationsNotDangling(cd.getAnnotations(), cType, dangling);
            for (Object fObj : cd.getStaticFields()) {
                checkFieldNotDangling((Field) fObj, cType, dangling);
            }
            for (Object fObj : cd.getInstanceFields()) {
                checkFieldNotDangling((Field) fObj, cType, dangling);
            }
            for (Object mObj : cd.getDirectMethods()) {
                checkMethodNotDangling((Method) mObj, cType, dangling);
            }
            for (Object mObj : cd.getVirtualMethods()) {
                checkMethodNotDangling((Method) mObj, cType, dangling);
            }
        }
        if (!dangling.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            sb.append("Dangling old class references remain in output DEX (").append(dangling.size()).append("):");
            int limit = Math.min(dangling.size(), 15);
            for (int i = 0; i < limit; i++) {
                sb.append("\n  ").append(dangling.get(i));
            }
            throw new IllegalStateException(sb.toString());
        }
    }

    private void checkTypeNotDangling(String desc, String where, String owner, List<String> dangling) {
        if (desc == null || danglingOldClasses.isEmpty()) {
            return;
        }
        String elem = elementType(desc);
        if (danglingOldClasses.contains(elem)) {
            dangling.add(owner + " [" + where + "] -> " + desc);
        }
    }

    private void checkFieldNotDangling(Field f, String owner, List<String> dangling) {
        checkTypeNotDangling(f.getType(), "field:" + f.getName(), owner, dangling);
        checkEncodedValueNotDangling(f.getInitialValue(), "fieldInit:" + f.getName(), owner, dangling);
        checkAnnotationsNotDangling(f.getAnnotations(), owner, dangling);
    }

    private void checkMethodNotDangling(Method m, String owner, List<String> dangling) {
        String label = "method:" + m.getName();
        checkTypeNotDangling(m.getReturnType(), label + ":ret", owner, dangling);
        List<?> params = m.getParameters();
        if (params != null) {
            for (Object pObj : params) {
                BaseMethodParameter p = (BaseMethodParameter) pObj;
                checkTypeNotDangling(p.getType(), label + ":param", owner, dangling);
                checkAnnotationsNotDangling(p.getAnnotations(), owner, dangling);
            }
        }
        checkAnnotationsNotDangling(m.getAnnotations(), owner, dangling);
        MethodImplementation impl = m.getImplementation();
        if (impl == null) {
            return;
        }
        for (Object insnObj : impl.getInstructions()) {
            if (insnObj instanceof ReferenceInstruction) {
                checkRefNotDangling(((ReferenceInstruction) insnObj).getReference(), label, owner, dangling);
                if (insnObj instanceof DualReferenceInstruction) {
                    checkRefNotDangling(((DualReferenceInstruction) insnObj).getReference2(), label, owner, dangling);
                }
            }
        }
        for (Object tbObj : impl.getTryBlocks()) {
            BaseTryBlock tb = (BaseTryBlock) tbObj;
            for (Object ehObj : tb.getExceptionHandlers()) {
                ExceptionHandler eh = (ExceptionHandler) ehObj;
                checkTypeNotDangling(eh.getExceptionType(), label + ":catch", owner, dangling);
            }
        }
    }

    private void checkRefNotDangling(Reference ref, String where, String owner, List<String> dangling) {
        if (ref == null || danglingOldClasses.isEmpty()) {
            return;
        }
        if (ref instanceof TypeReference) {
            checkTypeNotDangling(((TypeReference) ref).getType(), where + ":type", owner, dangling);
        } else if (ref instanceof FieldReference) {
            FieldReference fr = (FieldReference) ref;
            checkTypeNotDangling(fr.getDefiningClass(), where + ":fOwner", owner, dangling);
            checkTypeNotDangling(fr.getType(), where + ":fType", owner, dangling);
        } else if (ref instanceof MethodReference) {
            MethodReference mr = (MethodReference) ref;
            checkTypeNotDangling(mr.getDefiningClass(), where + ":mOwner", owner, dangling);
            checkTypeNotDangling(mr.getReturnType(), where + ":mRet", owner, dangling);
            List<?> params = mr.getParameterTypes();
            if (params != null) {
                for (Object p : params) {
                    checkTypeNotDangling(String.valueOf(p), where + ":mParam", owner, dangling);
                }
            }
        } else if (ref instanceof BaseMethodProtoReference) {
            BaseMethodProtoReference pr = (BaseMethodProtoReference) ref;
            checkTypeNotDangling(pr.getReturnType(), where + ":pRet", owner, dangling);
            List<?> params = pr.getParameterTypes();
            if (params != null) {
                for (Object p : params) {
                    checkTypeNotDangling(String.valueOf(p), where + ":pParam", owner, dangling);
                }
            }
        } else if (ref instanceof MethodHandleReference) {
            checkRefNotDangling(((MethodHandleReference) ref).getMemberReference(), where + ":mh", owner, dangling);
        } else if (ref instanceof BaseCallSiteReference) {
            BaseCallSiteReference cs = (BaseCallSiteReference) ref;
            checkRefNotDangling(cs.getMethodHandle(), where + ":csMh", owner, dangling);
            checkRefNotDangling(cs.getMethodProto(), where + ":csProto", owner, dangling);
            List<?> extra = cs.getExtraArguments();
            if (extra != null) {
                for (Object o : extra) {
                    checkEncodedValueNotDangling((EncodedValue) o, where + ":csArg", owner, dangling);
                }
            }
        }
    }

    private void checkAnnotationsNotDangling(Set<?> annotations, String owner, List<String> dangling) {
        if (annotations == null || danglingOldClasses.isEmpty()) {
            return;
        }
        for (Object obj : annotations) {
            Annotation a = (Annotation) obj;
            checkTypeNotDangling(a.getType(), "ann", owner, dangling);
            boolean isDalvikSig = "Ldalvik/annotation/Signature;".equals(a.getType());
            Set<?> els = a.getElements();
            if (els != null) {
                for (Object elObj : els) {
                    BaseAnnotationElement el = (BaseAnnotationElement) elObj;
                    EncodedValue ev = el.getValue();
                    if (isDalvikSig && "value".equals(el.getName()) && ev instanceof ArrayEncodedValue) {
                        StringBuilder joined = new StringBuilder();
                        boolean allStrings = true;
                        for (Object o : ((ArrayEncodedValue) ev).getValue()) {
                            if (o instanceof StringEncodedValue) {
                                joined.append(((StringEncodedValue) o).getValue());
                            } else {
                                allStrings = false;
                                break;
                            }
                        }
                        if (allStrings) {
                            Matcher m = DESC_TOKEN_PATTERN.matcher(joined.toString());
                            while (m.find()) {
                                checkTypeNotDangling(m.group(0), "sigAnn", owner, dangling);
                            }
                            continue;
                        }
                    }
                    checkEncodedValueNotDangling(ev, "annEl:" + el.getName(), owner, dangling);
                }
            }
        }
    }

    private void checkEncodedValueNotDangling(EncodedValue ev, String where, String owner, List<String> dangling) {
        if (ev == null || danglingOldClasses.isEmpty()) {
            return;
        }
        if (ev instanceof TypeEncodedValue) {
            checkTypeNotDangling(((TypeEncodedValue) ev).getValue(), where, owner, dangling);
        } else if (ev instanceof FieldEncodedValue) {
            checkRefNotDangling(((FieldEncodedValue) ev).getValue(), where, owner, dangling);
        } else if (ev instanceof EnumEncodedValue) {
            checkRefNotDangling(((EnumEncodedValue) ev).getValue(), where, owner, dangling);
        } else if (ev instanceof MethodEncodedValue) {
            checkRefNotDangling(((MethodEncodedValue) ev).getValue(), where, owner, dangling);
        } else if (ev instanceof MethodHandleEncodedValue) {
            checkRefNotDangling(((MethodHandleEncodedValue) ev).getValue(), where, owner, dangling);
        } else if (ev instanceof MethodTypeEncodedValue) {
            checkRefNotDangling(((MethodTypeEncodedValue) ev).getValue(), where, owner, dangling);
        } else if (ev instanceof AnnotationEncodedValue) {
            AnnotationEncodedValue aev = (AnnotationEncodedValue) ev;
            checkTypeNotDangling(aev.getType(), where + ":ann", owner, dangling);
            Set<?> els = aev.getElements();
            if (els != null) {
                for (Object elObj : els) {
                    BaseAnnotationElement el = (BaseAnnotationElement) elObj;
                    checkEncodedValueNotDangling(el.getValue(), where + ":" + el.getName(), owner, dangling);
                }
            }
        } else if (ev instanceof ArrayEncodedValue) {
            List<?> vals = ((ArrayEncodedValue) ev).getValue();
            if (vals != null) {
                for (Object o : vals) {
                    checkEncodedValueNotDangling((EncodedValue) o, where + "[]", owner, dangling);
                }
            }
        }
    }
}
