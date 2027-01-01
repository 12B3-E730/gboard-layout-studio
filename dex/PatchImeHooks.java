import brut.androlib.mod.SmaliMod;
import com.android.tools.smali.baksmali.Adaptors.ClassDefinition;
import com.android.tools.smali.baksmali.BaksmaliOptions;
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.dexbacked.raw.HeaderItem;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import java.io.File;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dynamically extracts and hooks Gboard's ImeDefCache (Laecp;) and InputMethodEntryManager (Laefh;)
 * using string/field structural markers (no hardcoded obfuscated names), writing a tiny hooks.dex.
 */
public final class PatchImeHooks {

    private static boolean methodContainsString(Method m, String needle) {
        MethodImplementation impl = m.getImplementation();
        if (impl == null) return false;
        for (Object obj : impl.getInstructions()) {
            if (obj instanceof ReferenceInstruction) {
                ReferenceInstruction ri = (ReferenceInstruction) obj;
                if (ri.getReferenceType() == 0) {
                    String s = String.valueOf(ri.getReference());
                    if (needle.equals(s) || s.equals("\"" + needle + "\"")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean containsString(ClassDef cd, String needle) {
        for (Object m : cd.getDirectMethods()) {
            if (methodContainsString((Method) m, needle)) return true;
        }
        for (Object m : cd.getVirtualMethods()) {
            if (methodContainsString((Method) m, needle)) return true;
        }
        return false;
    }

    private static String disassemble(ClassDef cd) throws Exception {
        StringWriter sw = new StringWriter();
        BaksmaliWriter bw = new BaksmaliWriter(sw, null);
        new ClassDefinition(new BaksmaliOptions(), cd).writeTo(bw);
        bw.flush();
        return sw.toString();
    }

    private static String transformSingleMethod(
        String smali,
        java.util.function.Predicate<String> predicate,
        java.util.function.Function<String, String> transform,
        String errMsg
    ) {
        String[] lines = smali.split("\n", -1);
        StringBuilder out = new StringBuilder(smali.length() + 512);
        boolean patched = false;
        int i = 0;
        while (i < lines.length) {
            String ln = lines[i];
            if (ln.startsWith(".method ")) {
                StringBuilder mb = new StringBuilder();
                int j = i;
                while (j < lines.length) {
                    mb.append(lines[j]).append('\n');
                    if (lines[j].trim().equals(".end method")) {
                        j++;
                        break;
                    }
                    j++;
                }
                String mBody = mb.toString();
                if (!patched && predicate.test(mBody)) {
                    mBody = transform.apply(mBody);
                    patched = true;
                }
                out.append(mBody);
                i = j;
            } else {
                out.append(ln);
                if (i + 1 < lines.length) out.append('\n');
                i++;
            }
        }
        if (!patched) {
            throw new IllegalStateException(errMsg);
        }
        return out.toString();
    }

    private static String methodHeaderLine(String mBody) {
        int nl = mBody.indexOf('\n');
        return nl >= 0 ? mBody.substring(0, nl) : mBody;
    }

    private static boolean isStaticMethod(String headerLine) {
        int lp = headerLine.indexOf('(');
        String prefix = lp >= 0 ? headerLine.substring(0, lp) : headerLine;
        return Pattern.compile("\\bstatic\\b").matcher(prefix).find();
    }

    private static java.util.List<String> parseParamDescriptors(String headerLine) {
        int lp = headerLine.indexOf('(');
        int rp = headerLine.indexOf(')', lp + 1);
        if (lp < 0 || rp < 0) {
            throw new IllegalStateException("Malformed method header: " + headerLine);
        }
        String raw = headerLine.substring(lp + 1, rp);
        java.util.List<String> out = new java.util.ArrayList<>();
        int i = 0;
        while (i < raw.length()) {
            int start = i;
            while (i < raw.length() && raw.charAt(i) == '[') i++;
            if (i >= raw.length()) {
                throw new IllegalStateException("Malformed parameter descriptor in: " + headerLine);
            }
            char c = raw.charAt(i);
            if (c == 'L') {
                int semi = raw.indexOf(';', i + 1);
                if (semi < 0) {
                    throw new IllegalStateException("Unterminated object descriptor in: " + headerLine);
                }
                i = semi + 1;
            } else {
                i++;
            }
            out.add(raw.substring(start, i));
        }
        return out;
    }

    private static int countParamSlots(String headerLine) {
        int slots = isStaticMethod(headerLine) ? 0 : 1;
        for (String desc : parseParamDescriptors(headerLine)) {
            slots += ("J".equals(desc) || "D".equals(desc)) ? 2 : 1;
        }
        return slots;
    }

    private static String getParamTypeAtRegister(String headerLine, int targetSlot) {
        int slot = 0;
        if (!isStaticMethod(headerLine)) {
            if (targetSlot == 0) return "<this>";
            slot = 1;
        }
        for (String desc : parseParamDescriptors(headerLine)) {
            int width = ("J".equals(desc) || "D".equals(desc)) ? 2 : 1;
            if (slot == targetSlot) return desc;
            slot += width;
            if (slot > targetSlot) return null;
        }
        return null;
    }

    private static int getLocalCount(String mBody) {
        Matcher m = Pattern.compile("(?m)^\\s*\\.(registers|locals)\\s+(\\d+)\\s*$").matcher(mBody);
        if (!m.find()) {
            throw new IllegalStateException("Missing .registers/.locals directive in: " + methodHeaderLine(mBody));
        }
        int val = Integer.parseInt(m.group(2));
        if ("locals".equals(m.group(1))) {
            return val;
        }
        int locals = val - countParamSlots(methodHeaderLine(mBody));
        if (locals < 0) {
            throw new IllegalStateException("Invalid .registers count (" + val + ") in: " + methodHeaderLine(mBody));
        }
        return locals;
    }

    private static String bumpLocals(String mBody, int delta) {
        if (delta == 0) return mBody;
        if (Pattern.compile("/range\\s+\\{[^}]*\\bv\\d+\\s*\\.\\.\\s*p\\d+").matcher(mBody).find()) {
            throw new IllegalStateException("Cannot safely bump registers due to v..p range instruction in: " + methodHeaderLine(mBody));
        }
        Matcher m = Pattern.compile("(?m)^(\\s*\\.(?:registers|locals)\\s+)(\\d+)(\\s*)$").matcher(mBody);
        if (!m.find()) {
            throw new IllegalStateException("Missing .registers/.locals directive in: " + methodHeaderLine(mBody));
        }
        int updated = Integer.parseInt(m.group(2)) + delta;
        return mBody.substring(0, m.start(2)) + updated + mBody.substring(m.end(2));
    }

    private static int[] findTwoDeadLowRegsAfter(String mBody, int afterPos, int origLocals) {
        int limit = Math.min(origLocals, 16);
        boolean[] used = new boolean[limit];
        String tail = mBody.substring(afterPos);
        Matcher rangeM = Pattern.compile("\\{[^}]*\\bv(\\d+)\\s*\\.\\.\\s*v(\\d+)").matcher(tail);
        while (rangeM.find()) {
            int a = Integer.parseInt(rangeM.group(1));
            int b = Integer.parseInt(rangeM.group(2));
            for (int r = Math.max(0, a); r <= Math.min(b, limit - 1); r++) {
                used[r] = true;
            }
        }
        Matcher wideM = Pattern.compile("(?m)^[ \\t]*([^\\n]*(?:wide|long|double|:J\\b|:D\\b|\\([^)]*[JD])[^\\n]*)$").matcher(tail);
        while (wideM.find()) {
            Matcher rv = Pattern.compile("\\bv(\\d+)\\b").matcher(wideM.group(1));
            while (rv.find()) {
                int r = Integer.parseInt(rv.group(1));
                if (r >= 0 && r < limit) used[r] = true;
                if (r + 1 >= 0 && r + 1 < limit) used[r + 1] = true;
            }
        }
        Matcher regM = Pattern.compile("\\bv(\\d+)\\b").matcher(tail);
        while (regM.find()) {
            int r = Integer.parseInt(regM.group(1));
            if (r >= 0 && r < limit) used[r] = true;
        }
        int first = -1;
        for (int r = 0; r < limit; r++) {
            if (!used[r]) {
                if (first < 0) {
                    first = r;
                } else {
                    return new int[]{first, r};
                }
            }
        }
        return null;
    }

    private static Opcodes resolveSourceOpcodes(DexBackedDexFile df) {
        int dexVer = HeaderItem.getVersion(df.dexBuffer.buf, df.dexBuffer.baseOffset);
        if (dexVer >= 35 && dexVer <= 41) {
            Opcodes ops = df.getDefaultOpcodes(dexVer);
            if (ops != null && ops.api > 0) {
                return ops;
            }
        }
        return new Opcodes(28, -1);
    }

    private static Opcodes pickHigherOpcodes(Opcodes current, Opcodes candidate) {
        if (candidate == null || candidate.api <= 0) return current;
        if (current == null || candidate.api > current.api) return candidate;
        return current;
    }

    private static String patchImeDefCache(String smali, String clsType) {
        return transformSingleMethod(
            smali,
            mBody -> mBody.contains("\"ImeDefCache.loadImeDefs\""),
            mBody -> {
                String hdr = methodHeaderLine(mBody);
                String p1Type = getParamTypeAtRegister(hdr, 1);
                if (!"Landroid/content/Context;".equals(p1Type)) {
                    throw new IllegalStateException(
                        "Expected p1 to be Landroid/content/Context; in ImeDefCache.loadImeDefs of " + clsType + ", got " + p1Type + " (" + hdr + ")"
                    );
                }
                Pattern callPat = Pattern.compile(
                    "(invoke-virtual\\s+\\{[^}]+\\},\\s+L[^;]+;->f\\(Z\\)(L[^;]+;)\\s*" +
                    "(?:\\.line\\s+\\d+\\s*)*" +
                    "move-result-object\\s+(v\\d+)[ \\t]*\\r?\\n\\s*)" +
                    "((?:(?::try_end_[^\\n]+|\\.catchall[^\\n]+|\\.line\\s+\\d+)\\s*)*)" +
                    "(invoke-static\\s+\\{\\},\\s+Landroid/os/Trace;->endSection\\(\\)V)"
                );
                Matcher cm = callPat.matcher(mBody);
                if (!cm.find()) {
                    throw new IllegalStateException("Missing f(Z) builder build anchor in " + clsType);
                }
                String mapType = cm.group(2);
                String resReg = cm.group(3);
                int resIdx = Integer.parseInt(resReg.substring(1));
                int origLocals = getLocalCount(mBody);
                int s1Idx = origLocals;
                int s2Idx = origLocals + 1;
                if (s2Idx > 255) {
                    throw new IllegalStateException("Insufficient register headroom in ImeDefCache.loadImeDefs of " + clsType + " (locals=" + origLocals + ")");
                }
                String s1 = "v" + s1Idx;
                String s2 = "v" + s2Idx;
                String invokeHook = (s2Idx <= 15)
                    ? "    invoke-static {" + s1 + ", " + s2 + "}, Lcom/custom/gboard/StudioSubtypeMux;->augmentImeDefMap(Landroid/content/Context;Ljava/util/Map;)Ljava/lang/Object;\n"
                    : "    invoke-static/range {" + s1 + " .. " + s2 + "}, Lcom/custom/gboard/StudioSubtypeMux;->augmentImeDefMap(Landroid/content/Context;Ljava/util/Map;)Ljava/lang/Object;\n";
                String storeRes = (resIdx <= 255)
                    ? "    move-object/from16 " + resReg + ", " + s1 + "\n"
                    : "    move-object/16 " + resReg + ", " + s1 + "\n";

                String hook =
                    "\n    move-object/from16 " + s1 + ", p1\n" +
                    "    move-object/from16 " + s2 + ", " + resReg + "\n" +
                    invokeHook +
                    "    move-result-object " + s1 + "\n" +
                    "    check-cast " + s1 + ", " + mapType + "\n" +
                    storeRes + "\n    ";

                String updated = mBody.substring(0, cm.end(1)) + hook + mBody.substring(cm.end(1));
                return bumpLocals(updated, 2);
            },
            "Missing ImeDefCache.loadImeDefs in " + clsType
        );
    }

    private static final class SymbolMap {
        final java.util.Map<String, String> classMap = new java.util.LinkedHashMap<>();
        final java.util.Map<String, String> fieldMap = new java.util.LinkedHashMap<>();
        final java.util.Map<String, String> methodMap = new java.util.LinkedHashMap<>();
        final java.util.Map<String, String> jpPrimeMethods = new java.util.LinkedHashMap<>();

        static SymbolMap load(Path path) throws Exception {
            SymbolMap map = new SymbolMap();
            java.util.List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            java.util.Set<String> jpCanonSet = new java.util.HashSet<>(java.util.Arrays.asList(JP_PRIME_REQUIRED_METHODS));
            for (String line : lines) {
                String raw = line.trim();
                if (raw.isEmpty() || raw.startsWith("#")) continue;
                String[] parts = line.split("\t", -1);
                String kind = parts[0];
                if ("C".equals(kind) && parts.length >= 3) {
                    map.classMap.put(parts[1], parts[2]);
                } else if ("F".equals(kind) && parts.length >= 5) {
                    map.fieldMap.put(parts[1] + "->" + parts[2] + ":" + parts[3], parts[4]);
                } else if ("M".equals(kind) && parts.length >= 5) {
                    String owner = parts[1];
                    String oldName = parts[2];
                    String sig = parts[3];
                    String newName = parts[4];
                    map.methodMap.put(owner + "->" + oldName + sig, newName);
                    if (JP_PRIME_TYPE.equals(owner) && jpCanonSet.contains(oldName)) {
                        String prev = map.jpPrimeMethods.put(oldName, newName);
                        if (prev != null && !prev.equals(newName)) {
                            throw new IllegalStateException(
                                "Conflicting JapanesePrimeKeyboard method mapping for " + oldName + ": " + prev + " vs " + newName
                            );
                        }
                    }
                }
            }
            return map;
        }

        java.util.List<String> resolveJapanesePrimeMethods() {
            java.util.List<String> out = new java.util.ArrayList<>(JP_PRIME_REQUIRED_METHODS.length);
            for (String canon : JP_PRIME_REQUIRED_METHODS) {
                String resolved = jpPrimeMethods.get(canon);
                out.add((resolved != null && !resolved.isEmpty()) ? resolved : canon);
            }
            return out;
        }

        String resolveEntryManagerInitField() {
            String resolved = fieldMap.get("Laefh;->t:Z");
            return (resolved != null && !resolved.isEmpty()) ? resolved : "t";
        }

        String resolveEntryManagerContextField() {
            String resolved = fieldMap.get("Laefh;->j:Landroid/content/Context;");
            return (resolved != null && !resolved.isEmpty()) ? resolved : null;
        }
    }

    private static String patchEntryManager(String smali, String clsType, SymbolMap symbols) {
        // 1. Find Context instance field (e.g. ".field public final j:Landroid/content/Context;")
        String expectedCtxField = symbols != null ? symbols.resolveEntryManagerContextField() : null;
        Matcher ctxFieldMatcher = CTX_FIELD_PAT.matcher(smali);
        java.util.List<String> ctxFields = new java.util.ArrayList<>();
        while (ctxFieldMatcher.find()) {
            ctxFields.add(ctxFieldMatcher.group(1));
        }
        if (ctxFields.isEmpty()) {
            throw new IllegalStateException("Missing Context field in " + clsType);
        }
        String ctxField;
        if (expectedCtxField != null) {
            if (!ctxFields.contains(expectedCtxField)) {
                throw new IllegalStateException(
                    "Resolved Context field " + expectedCtxField + " not found in " + clsType + " (found: " + ctxFields + ")"
                );
            }
            ctxField = expectedCtxField;
        } else {
            ctxField = ctxFields.get(0);
        }

        // 2. Patch private CharSequence variant-label method accessing KeyboardGroupDef->e:I
        Pattern sigPat = Pattern.compile("^\\.method private (?:final )?\\S+\\(L[^;]+;Z\\)Ljava/lang/CharSequence;\\s");
        smali = transformSingleMethod(
            smali,
            mBody -> sigPat.matcher(mBody).find() && mBody.contains("KeyboardGroupDef;->e:I"),
            mBody -> {
                Matcher hdrM = Pattern.compile("(\\.method [^\\n]+\\n\\s+\\.(?:registers|locals)\\s+\\d+(?:\\s+\\.param[^\\n]*\\n(?:\\s+\\.end param)?)*\\n)").matcher(mBody);
                if (!hdrM.find()) {
                    throw new IllegalStateException("Unable to locate header in variant label method of " + clsType);
                }
                int locals = getLocalCount(mBody);
                String hook =
                    "\n    move-object/from16 v0, p0\n" +
                    "    iget-object v0, v0, " + clsType + "->" + ctxField + ":Landroid/content/Context;\n" +
                    "    move-object/from16 v1, p1\n" +
                    "    invoke-static {v0, v1}, Lcom/custom/gboard/StudioSubtypeMux;->resolveVariantLabelForEntry(Landroid/content/Context;Ljava/lang/Object;)Ljava/lang/CharSequence;\n" +
                    "    move-result-object v0\n" +
                    "    if-eqz v0, :studio_lbl_miss\n" +
                    "    return-object v0\n" +
                    "    :studio_lbl_miss\n";
                String updated = mBody.substring(0, hdrM.end(1)) + hook + mBody.substring(hdrM.end(1));
                return locals < 2 ? bumpLocals(updated, 2 - locals) : updated;
            },
            "Missing variant-label method in " + clsType
        );

        // 3. Hook initialization completion inside ONLY the method containing "Notify InputMethodEntryManager initialized"
        String expectedInitField = symbols != null ? symbols.resolveEntryManagerInitField() : "t";
        boolean hasExplicitInitField = symbols != null && symbols.fieldMap.containsKey("Laefh;->t:Z");
        smali = transformSingleMethod(
            smali,
            mBody -> mBody.contains("\"Notify InputMethodEntryManager initialized\""),
            mBody -> {
                if (isStaticMethod(methodHeaderLine(mBody))) {
                    throw new IllegalStateException("Expected non-static initialized method in " + clsType);
                }
                Pattern putPat = Pattern.compile("(iput-boolean\\s+[vp]\\d+,\\s+[vp]\\d+,\\s+" + Pattern.quote(clsType) + "->([a-zA-Z0-9_$]+):Z)");
                Matcher pm = putPat.matcher(mBody);
                int matchCount = 0;
                int singleEnd = -1;
                int initFieldCount = 0;
                int initFieldEnd = -1;
                java.util.List<String> matchedFields = new java.util.ArrayList<>();
                while (pm.find()) {
                    matchCount++;
                    singleEnd = pm.end(1);
                    String fname = pm.group(2);
                    matchedFields.add(fname);
                    if (expectedInitField.equals(fname)) {
                        initFieldCount++;
                        initFieldEnd = pm.end(1);
                    }
                }
                int insertAt;
                if (matchCount == 0) {
                    throw new IllegalStateException("Missing initialized boolean put in " + clsType);
                } else if (matchCount == 1) {
                    if (hasExplicitInitField && initFieldCount == 0) {
                        throw new IllegalStateException(
                            "Resolved initialized field " + expectedInitField + " disagrees with single iput-boolean in " + clsType + ": " + matchedFields
                        );
                    }
                    insertAt = singleEnd;
                } else if (initFieldCount == 1) {
                    insertAt = initFieldEnd;
                } else {
                    throw new IllegalStateException(
                        "Ambiguous initialized boolean puts in " + clsType + " (expected " + expectedInitField + "): " + matchedFields
                    );
                }

                int origLocals = getLocalCount(mBody);
                int s1Idx;
                int s2Idx;
                boolean needBump = false;
                if (origLocals + 2 <= 16) {
                    s1Idx = origLocals;
                    s2Idx = origLocals + 1;
                    needBump = true;
                } else {
                    int[] dead = findTwoDeadLowRegsAfter(mBody, insertAt, origLocals);
                    if (dead == null) {
                        throw new IllegalStateException(
                            "No two safe scratch registers (v0..v15) available in initialized method of " + clsType + " (locals=" + origLocals + ")"
                        );
                    }
                    s1Idx = dead[0];
                    s2Idx = dead[1];
                }
                String s1 = "v" + s1Idx;
                String s2 = "v" + s2Idx;
                String regCall =
                    "\n    move-object/from16 " + s2 + ", p0\n" +
                    "    iget-object " + s1 + ", " + s2 + ", " + clsType + "->" + ctxField + ":Landroid/content/Context;\n" +
                    "    invoke-static {" + s1 + ", " + s2 + "}, Lcom/custom/gboard/StudioSubtypeMux;->onEntryManagerReady(Landroid/content/Context;Ljava/lang/Object;)V\n";
                String updated = mBody.substring(0, insertAt) + regCall + mBody.substring(insertAt);
                return needBump ? bumpLocals(updated, 2) : updated;
            },
            "Missing Notify InputMethodEntryManager initialized method in " + clsType
        );
        return smali;
    }

    private static Pattern buildUnfinalMethodPattern(java.util.Collection<String> requiredMethodNames) {
        StringBuilder alt = new StringBuilder();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>(requiredMethodNames);
        for (String name : seen) {
            if (alt.length() > 0) alt.append('|');
            alt.append(Pattern.quote(name));
        }
        return Pattern.compile("(?m)^\\.method (public|protected) final (" + alt + ")\\(");
    }

    private static String unfinalJapanesePrimeMethods(String smali, java.util.Collection<String> requiredMethodNames) {
        java.util.Set<String> required = new java.util.LinkedHashSet<>(requiredMethodNames);
        Pattern p = buildUnfinalMethodPattern(required);
        Matcher m = p.matcher(smali);
        java.util.Set<String> unfinaled = new java.util.HashSet<>();
        StringBuffer sb = new StringBuffer(smali.length());
        while (m.find()) {
            unfinaled.add(m.group(2));
            m.appendReplacement(sb, Matcher.quoteReplacement(".method " + m.group(1) + " " + m.group(2) + "("));
        }
        m.appendTail(sb);
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (String name : required) {
            if (!unfinaled.contains(name)) {
                missing.add(name);
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                "Expected final lifecycle methods missing or not final on JapanesePrimeKeyboard: " + missing
            );
        }
        return sb.toString();
    }

    private static final Pattern IMEC_BUILD_CALL_PAT = Pattern.compile(
        "(invoke-virtual\\s+\\{[^}]+\\},\\s+L[^;]+;->f\\(Z\\)(L[^;]+;)\\s*" +
        "(?:\\.line\\s+\\d+\\s*)*" +
        "move-result-object\\s+(v\\d+)[ \\t]*\\r?\\n\\s*)" +
        "((?:(?::try_end_[^\\n]+|\\.catchall[^\\n]+|\\.line\\s+\\d+)\\s*)*)" +
        "(invoke-static\\s+\\{\\},\\s+Landroid/os/Trace;->endSection\\(\\)V)"
    );
    private static final Pattern CTX_FIELD_PAT = Pattern.compile(
        "\\.field\\s+(?:public|protected|private)?\\s*(?:final\\s+)?([a-zA-Z0-9_$]+):Landroid/content/Context;"
    );
    private static final Pattern VARIANT_LABEL_SIG_PAT = Pattern.compile(
        "^\\.method private (?:final )?\\S+\\(L[^;]+;Z\\)Ljava/lang/CharSequence;\\s"
    );
    private static final Pattern VARIANT_LABEL_HDR_PAT = Pattern.compile(
        "(\\.method [^\\n]+\\n\\s+\\.(?:registers|locals)\\s+\\d+(?:\\s+\\.param[^\\n]*\\n(?:\\s+\\.end param)?)*\\n)"
    );
    private static final String[] JP_PRIME_REQUIRED_METHODS = {"cF", "e", "eh", "f", "m"};
    private static final String JP_PRIME_TYPE =
        "Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;";

    private static java.util.List<String> extractMethods(String smali, java.util.function.Predicate<String> predicate) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String[] lines = smali.split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            if (lines[i].startsWith(".method ")) {
                StringBuilder mb = new StringBuilder();
                int j = i;
                while (j < lines.length) {
                    mb.append(lines[j]).append('\n');
                    if (lines[j].trim().equals(".end method")) {
                        j++;
                        break;
                    }
                    j++;
                }
                String mBody = mb.toString();
                if (predicate.test(mBody)) {
                    out.add(mBody);
                }
                i = j;
            } else {
                i++;
            }
        }
        return out;
    }

    private static void reportHook(String name, String status, String detail) {
        System.out.println("HOOK_REPORT " + name + " " + status + " " + detail);
    }

    private static int runCheckMode(java.util.List<File> inDexes, SymbolMap symbols) throws Exception {
        java.util.List<ClassDef> imeCacheMatches = new java.util.ArrayList<>();
        java.util.List<Integer> imeCacheDexIdxs = new java.util.ArrayList<>();
        java.util.List<ClassDef> entryMgrMatches = new java.util.ArrayList<>();
        java.util.List<Integer> entryMgrDexIdxs = new java.util.ArrayList<>();
        java.util.List<ClassDef> jpPrimeMatches = new java.util.ArrayList<>();
        java.util.List<Integer> jpPrimeDexIdxs = new java.util.ArrayList<>();

        Opcodes ops = new Opcodes(35, 0);
        for (int idx = 0; idx < inDexes.size(); idx++) {
            File f = inDexes.get(idx);
            var cont = DexFileFactory.loadDexContainer(f, ops);
            var df = cont.getEntry((String) cont.getDexEntryNames().get(0)).getDexFile();
            int cCount = df.classSection.size();
            for (int i = 0; i < cCount; i++) {
                ClassDef cd = (ClassDef) df.classSection.get(i);
                String tp = cd.getType();
                if (containsString(cd, "ImeDefCache.loadImeDefs")) {
                    imeCacheMatches.add(cd);
                    imeCacheDexIdxs.add(idx);
                }
                if (containsString(cd, "enableInputMethodEntries is called before initialized")) {
                    entryMgrMatches.add(cd);
                    entryMgrDexIdxs.add(idx);
                }
                if (JP_PRIME_TYPE.equals(tp)) {
                    jpPrimeMatches.add(cd);
                    jpPrimeDexIdxs.add(idx);
                }
            }
        }

        boolean ok = true;

        // 1. ImeDefCache class
        ClassDef imeCacheDef = null;
        if (imeCacheMatches.size() == 1) {
            imeCacheDef = imeCacheMatches.get(0);
            String expectedImeCache = symbols != null ? symbols.classMap.get("Laecp;") : null;
            if (expectedImeCache != null && !expectedImeCache.equals(imeCacheDef.getType())) {
                reportHook("ImeDefCache_class", "MISSING",
                    "symbols.map Laecp;->" + expectedImeCache + " != structural " + imeCacheDef.getType());
                ok = false;
            } else {
                String symNote = expectedImeCache != null ? " symbols=OK" : "";
                reportHook("ImeDefCache_class", "MATCHED", "dex=" + imeCacheDexIdxs.get(0) + " type=" + imeCacheDef.getType() + symNote);
            }
        } else if (imeCacheMatches.isEmpty()) {
            reportHook("ImeDefCache_class", "MISSING", "no class contains \"ImeDefCache.loadImeDefs\"");
            ok = false;
        } else {
            reportHook("ImeDefCache_class", "AMBIGUOUS", "matches=" + imeCacheMatches.size());
            ok = false;
        }

        // 2. ImeDefCache.loadImeDefs hook anchor
        if (imeCacheDef == null) {
            reportHook("ImeDefCache_loadImeDefs", "MISSING", "skipped (ImeDefCache class unavailable)");
            ok = false;
        } else {
            String smali = disassemble(imeCacheDef);
            java.util.List<String> loadMethods = extractMethods(smali, m -> m.contains("\"ImeDefCache.loadImeDefs\""));
            if (loadMethods.size() != 1) {
                reportHook("ImeDefCache_loadImeDefs", loadMethods.isEmpty() ? "MISSING" : "AMBIGUOUS",
                    "methodMatches=" + loadMethods.size() + " in " + imeCacheDef.getType());
                ok = false;
            } else {
                String mBody = loadMethods.get(0);
                String hdr = methodHeaderLine(mBody);
                String p1Type = getParamTypeAtRegister(hdr, 1);
                if (!"Landroid/content/Context;".equals(p1Type)) {
                    reportHook("ImeDefCache_loadImeDefs", "MISSING", "p1=" + p1Type + " expected Landroid/content/Context;");
                    ok = false;
                } else {
                    Matcher cm = IMEC_BUILD_CALL_PAT.matcher(mBody);
                    if (!cm.find()) {
                        reportHook("ImeDefCache_loadImeDefs", "MISSING", "missing f(Z)/Trace.endSection() anchor");
                        ok = false;
                    } else {
                        int origLocals = getLocalCount(mBody);
                        if (origLocals + 1 > 255) {
                            reportHook("ImeDefCache_loadImeDefs", "MISSING", "insufficient register headroom locals=" + origLocals);
                            ok = false;
                        } else {
                            reportHook("ImeDefCache_loadImeDefs", "MATCHED", "p1=Context locals=" + origLocals + " mapType=" + cm.group(2));
                        }
                    }
                }
            }
        }

        // 3. InputMethodEntryManager class
        ClassDef entryMgrDef = null;
        String entryMgrSmali = null;
        if (entryMgrMatches.size() == 1) {
            entryMgrDef = entryMgrMatches.get(0);
            entryMgrSmali = disassemble(entryMgrDef);
            String expectedEntryMgr = symbols != null ? symbols.classMap.get("Laefh;") : null;
            if (expectedEntryMgr != null && !expectedEntryMgr.equals(entryMgrDef.getType())) {
                reportHook("InputMethodEntryManager_class", "MISSING",
                    "symbols.map Laefh;->" + expectedEntryMgr + " != structural " + entryMgrDef.getType());
                ok = false;
            } else {
                String symNote = expectedEntryMgr != null ? " symbols=OK" : "";
                reportHook("InputMethodEntryManager_class", "MATCHED", "dex=" + entryMgrDexIdxs.get(0) + " type=" + entryMgrDef.getType() + symNote);
            }
        } else if (entryMgrMatches.isEmpty()) {
            reportHook("InputMethodEntryManager_class", "MISSING", "no class contains \"enableInputMethodEntries is called before initialized\"");
            ok = false;
        } else {
            reportHook("InputMethodEntryManager_class", "AMBIGUOUS", "matches=" + entryMgrMatches.size());
            ok = false;
        }

        // 4. InputMethodEntryManager Context field
        if (entryMgrSmali == null) {
            reportHook("InputMethodEntryManager_context_field", "MISSING", "skipped (InputMethodEntryManager unavailable)");
            ok = false;
        } else {
            String expectedCtxField = symbols != null ? symbols.resolveEntryManagerContextField() : null;
            Matcher ctxM = CTX_FIELD_PAT.matcher(entryMgrSmali);
            java.util.List<String> ctxFields = new java.util.ArrayList<>();
            while (ctxM.find()) ctxFields.add(ctxM.group(1));
            if (ctxFields.isEmpty()) {
                reportHook("InputMethodEntryManager_context_field", "MISSING", "no android/content/Context field");
                ok = false;
            } else if (expectedCtxField != null && !ctxFields.contains(expectedCtxField)) {
                reportHook("InputMethodEntryManager_context_field", "MISSING",
                    "symbols.map field=" + expectedCtxField + " not in " + ctxFields);
                ok = false;
            } else if (ctxFields.size() == 1) {
                reportHook("InputMethodEntryManager_context_field", "MATCHED",
                    "field=" + ctxFields.get(0) + (expectedCtxField != null ? " symbols=OK" : ""));
            } else if (expectedCtxField != null) {
                reportHook("InputMethodEntryManager_context_field", "MATCHED",
                    "field=" + expectedCtxField + " symbols=OK all=" + ctxFields);
            } else {
                reportHook("InputMethodEntryManager_context_field", "MATCHED", "first=" + ctxFields.get(0) + " all=" + ctxFields);
            }
        }

        // 5. InputMethodEntryManager variant-label method
        if (entryMgrSmali == null) {
            reportHook("InputMethodEntryManager_variant_label", "MISSING", "skipped (InputMethodEntryManager unavailable)");
            ok = false;
        } else {
            java.util.List<String> lblMethods = extractMethods(
                entryMgrSmali,
                m -> VARIANT_LABEL_SIG_PAT.matcher(m).find() && m.contains("KeyboardGroupDef;->e:I")
            );
            if (lblMethods.size() != 1) {
                reportHook("InputMethodEntryManager_variant_label", lblMethods.isEmpty() ? "MISSING" : "AMBIGUOUS",
                    "methodMatches=" + lblMethods.size());
                ok = false;
            } else {
                String mBody = lblMethods.get(0);
                Matcher hdrM = VARIANT_LABEL_HDR_PAT.matcher(mBody);
                if (!hdrM.find()) {
                    reportHook("InputMethodEntryManager_variant_label", "MISSING", "unable to parse method header");
                    ok = false;
                } else {
                    reportHook("InputMethodEntryManager_variant_label", "MATCHED", "locals=" + getLocalCount(mBody));
                }
            }
        }

        // 6. InputMethodEntryManager initialized method
        if (entryMgrSmali == null || entryMgrDef == null) {
            reportHook("InputMethodEntryManager_initialized", "MISSING", "skipped (InputMethodEntryManager unavailable)");
            ok = false;
        } else {
            String clsType = entryMgrDef.getType();
            java.util.List<String> initMethods = extractMethods(
                entryMgrSmali,
                m -> m.contains("\"Notify InputMethodEntryManager initialized\"")
            );
            if (initMethods.size() != 1) {
                reportHook("InputMethodEntryManager_initialized", initMethods.isEmpty() ? "MISSING" : "AMBIGUOUS",
                    "methodMatches=" + initMethods.size());
                ok = false;
            } else {
                String mBody = initMethods.get(0);
                if (isStaticMethod(methodHeaderLine(mBody))) {
                    reportHook("InputMethodEntryManager_initialized", "MISSING", "expected non-static method");
                    ok = false;
                } else {
                    String expectedInitField = symbols != null ? symbols.resolveEntryManagerInitField() : "t";
                    boolean hasExplicitInitField = symbols != null && symbols.fieldMap.containsKey("Laefh;->t:Z");
                    Pattern putPat = Pattern.compile("(iput-boolean\\s+[vp]\\d+,\\s+[vp]\\d+,\\s+" + Pattern.quote(clsType) + "->([a-zA-Z0-9_$]+):Z)");
                    Matcher pm = putPat.matcher(mBody);
                    int matchCount = 0;
                    int singleEnd = -1;
                    int initFieldCount = 0;
                    int initFieldEnd = -1;
                    java.util.List<String> matchedFields = new java.util.ArrayList<>();
                    while (pm.find()) {
                        matchCount++;
                        singleEnd = pm.end(1);
                        String fname = pm.group(2);
                        matchedFields.add(fname);
                        if (expectedInitField.equals(fname)) {
                            initFieldCount++;
                            initFieldEnd = pm.end(1);
                        }
                    }
                    int insertAt = -1;
                    if (matchCount == 0) {
                        reportHook("InputMethodEntryManager_initialized", "MISSING", "missing iput-boolean");
                        ok = false;
                    } else if (matchCount == 1) {
                        if (hasExplicitInitField && initFieldCount == 0) {
                            reportHook("InputMethodEntryManager_initialized", "MISSING",
                                "symbols.map field=" + expectedInitField + " != found=" + matchedFields);
                            ok = false;
                        } else {
                            insertAt = singleEnd;
                        }
                    } else if (initFieldCount == 1) {
                        insertAt = initFieldEnd;
                    } else {
                        reportHook("InputMethodEntryManager_initialized", "AMBIGUOUS",
                            "iput-boolean fields=" + matchedFields + " expected=" + expectedInitField);
                        ok = false;
                    }
                    if (insertAt >= 0) {
                        int origLocals = getLocalCount(mBody);
                        if (origLocals + 2 <= 16) {
                            reportHook("InputMethodEntryManager_initialized", "MATCHED",
                                "fields=" + matchedFields + " expected=" + expectedInitField + " locals=" + origLocals + " scratch=bump2");
                        } else {
                            int[] dead = findTwoDeadLowRegsAfter(mBody, insertAt, origLocals);
                            if (dead == null) {
                                reportHook("InputMethodEntryManager_initialized", "MISSING",
                                    "no two safe scratch registers locals=" + origLocals);
                                ok = false;
                            } else {
                                reportHook("InputMethodEntryManager_initialized", "MATCHED",
                                    "fields=" + matchedFields + " expected=" + expectedInitField + " locals=" + origLocals + " scratch=v" + dead[0] + ",v" + dead[1]);
                            }
                        }
                    }
                }
            }
        }

        // 7. JapanesePrimeKeyboard + 5 final lifecycle methods
        if (jpPrimeMatches.isEmpty()) {
            reportHook("JapanesePrimeKeyboard", "WARN", "class not present in input DEX files");
        } else if (jpPrimeMatches.size() > 1) {
            reportHook("JapanesePrimeKeyboard", "AMBIGUOUS", "matches=" + jpPrimeMatches.size());
            ok = false;
        } else {
            ClassDef jpDef = jpPrimeMatches.get(0);
            String jpSmali = disassemble(jpDef);
            java.util.List<String> reqMethods = symbols != null
                ? symbols.resolveJapanesePrimeMethods()
                : java.util.Arrays.asList(JP_PRIME_REQUIRED_METHODS);
            Pattern p = buildUnfinalMethodPattern(reqMethods);
            Matcher m = p.matcher(jpSmali);
            java.util.Set<String> found = new java.util.HashSet<>();
            while (m.find()) found.add(m.group(2));
            java.util.List<String> missing = new java.util.ArrayList<>();
            for (String req : reqMethods) {
                if (!found.contains(req)) missing.add(req);
            }
            if (missing.isEmpty()) {
                reportHook("JapanesePrimeKeyboard", "MATCHED",
                    "dex=" + jpPrimeDexIdxs.get(0) + " finalMethods=" + found.size() + "/" + reqMethods.size() + " methods=" + reqMethods);
            } else {
                reportHook("JapanesePrimeKeyboard", "MISSING", "missingOrNotFinal=" + missing + " expected=" + reqMethods);
                ok = false;
            }
        }

        return ok ? 0 : 1;
    }

    private static void printUsage() {
        System.err.println("Usage: PatchImeHooks [--symbols <symbols.map>] <out_hooks_dex> <in_dex_1> [<in_dex_2> ...]");
        System.err.println("   or: PatchImeHooks <classes_dex> <out_hooks_dex>");
        System.err.println("   or: PatchImeHooks --check [--symbols <symbols.map>] <in_dex_1> [<in_dex_2> ...]");
    }

    public static void main(String[] args) throws Exception {
        boolean checkMode = false;
        String symbolsPath = null;
        java.util.List<String> positional = new java.util.ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if ("--check".equals(a)) {
                checkMode = true;
            } else if ("--symbols".equals(a)) {
                if (i + 1 >= args.length) {
                    printUsage();
                    System.exit(2);
                }
                symbolsPath = args[++i];
            } else if (a.startsWith("--symbols=")) {
                symbolsPath = a.substring("--symbols=".length());
            } else {
                positional.add(a);
            }
        }

        SymbolMap symbols = null;
        if (symbolsPath != null && !symbolsPath.isEmpty()) {
            symbols = SymbolMap.load(Path.of(symbolsPath));
        }

        if (checkMode) {
            if (positional.isEmpty()) {
                printUsage();
                System.exit(2);
            }
            java.util.List<File> checkDexes = new java.util.ArrayList<>();
            for (String p : positional) {
                checkDexes.add(new File(p));
            }
            System.exit(runCheckMode(checkDexes, symbols));
        }
        if (positional.size() < 2) {
            printUsage();
            System.exit(2);
        }
        File outDex;
        java.util.List<File> inDexes = new java.util.ArrayList<>();
        if (symbols == null && positional.size() == 2) {
            inDexes.add(new File(positional.get(0)));
            outDex = new File(positional.get(1));
        } else {
            outDex = new File(positional.get(0));
            for (int i = 1; i < positional.size(); i++) {
                inDexes.add(new File(positional.get(i)));
            }
        }

        ClassDef imeCacheDef = null;
        int imeCacheDexIdx = -1;
        ClassDef entryMgrDef = null;
        int entryMgrDexIdx = -1;
        ClassDef jpPrimeDef = null;
        int jpPrimeDexIdx = -1;

        Opcodes ops = new Opcodes(35, 0);
        Opcodes targetOpcodes = null;
        for (int idx = 0; idx < inDexes.size(); idx++) {
            File f = inDexes.get(idx);
            var cont = DexFileFactory.loadDexContainer(f, ops);
            var df = cont.getEntry((String) cont.getDexEntryNames().get(0)).getDexFile();
            Opcodes srcOps = resolveSourceOpcodes(df);
            int cCount = df.classSection.size();
            for (int i = 0; i < cCount; i++) {
                ClassDef cd = (ClassDef) df.classSection.get(i);
                String tp = cd.getType();
                if (imeCacheDef == null && containsString(cd, "ImeDefCache.loadImeDefs")) {
                    imeCacheDef = cd;
                    imeCacheDexIdx = idx;
                    targetOpcodes = pickHigherOpcodes(targetOpcodes, srcOps);
                }
                if (entryMgrDef == null && containsString(cd, "enableInputMethodEntries is called before initialized")) {
                    entryMgrDef = cd;
                    entryMgrDexIdx = idx;
                    targetOpcodes = pickHigherOpcodes(targetOpcodes, srcOps);
                }
                if (jpPrimeDef == null && "Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;".equals(tp)) {
                    jpPrimeDef = cd;
                    jpPrimeDexIdx = idx;
                    targetOpcodes = pickHigherOpcodes(targetOpcodes, srcOps);
                }
            }
        }
        if (imeCacheDef == null || entryMgrDef == null) {
            throw new IllegalStateException("Failed to locate target classes: imeCache=" + imeCacheDef + " entryMgr=" + entryMgrDef);
        }
        if (targetOpcodes == null) {
            targetOpcodes = new Opcodes(28, -1);
        }
        if (symbols != null) {
            String expectedImeCache = symbols.classMap.get("Laecp;");
            if (expectedImeCache != null && !expectedImeCache.equals(imeCacheDef.getType())) {
                throw new IllegalStateException(
                    "symbols.map Laecp;->" + expectedImeCache + " disagrees with structural match " + imeCacheDef.getType()
                );
            }
            String expectedEntryMgr = symbols.classMap.get("Laefh;");
            if (expectedEntryMgr != null && !expectedEntryMgr.equals(entryMgrDef.getType())) {
                throw new IllegalStateException(
                    "symbols.map Laefh;->" + expectedEntryMgr + " disagrees with structural match " + entryMgrDef.getType()
                );
            }
        }
        int targetApi = targetOpcodes.api > 0 ? targetOpcodes.api : 28;

        String imeCacheSmali = patchImeDefCache(disassemble(imeCacheDef), imeCacheDef.getType());
        String entryMgrSmali = patchEntryManager(disassemble(entryMgrDef), entryMgrDef.getType(), symbols);

        Path tmpDir = Files.createTempDirectory("ime_hooks_");
        try {
            File f1 = tmpDir.resolve("ImeCache.smali").toFile();
            File f2 = tmpDir.resolve("EntryMgr.smali").toFile();
            Files.write(f1.toPath(), imeCacheSmali.getBytes(StandardCharsets.UTF_8));
            Files.write(f2.toPath(), entryMgrSmali.getBytes(StandardCharsets.UTF_8));

            DexBuilder builder = new DexBuilder(targetOpcodes);
            if (!SmaliMod.assembleSmaliFile(f1, builder, targetApi)) {
                throw new IllegalStateException("Failed assembling " + imeCacheDef.getType());
            }
            if (!SmaliMod.assembleSmaliFile(f2, builder, targetApi)) {
                throw new IllegalStateException("Failed assembling " + entryMgrDef.getType());
            }
            if (jpPrimeDef != null) {
                java.util.List<String> jpReqMethods = symbols != null
                    ? symbols.resolveJapanesePrimeMethods()
                    : java.util.Arrays.asList(JP_PRIME_REQUIRED_METHODS);
                String jpSmali = unfinalJapanesePrimeMethods(disassemble(jpPrimeDef), jpReqMethods);
                File f3 = tmpDir.resolve("JapanesePrimeKeyboard.smali").toFile();
                Files.write(f3.toPath(), jpSmali.getBytes(StandardCharsets.UTF_8));
                if (!SmaliMod.assembleSmaliFile(f3, builder, targetApi)) {
                    throw new IllegalStateException("Failed assembling " + jpPrimeDef.getType());
                }
            }
            if (outDex.exists()) outDex.delete();
            File parent = outDex.getParentFile();
            if (parent != null) parent.mkdirs();
            builder.writeTo(new FileDataStore(outDex));
        } finally {
            for (File f : tmpDir.toFile().listFiles()) f.delete();
            tmpDir.toFile().delete();
        }
        System.out.println("HOOKED_CLASSES=" + imeCacheDef.getType() + "," + entryMgrDef.getType());
        System.out.println("DEX_TARGET=" + imeCacheDexIdx + ":" + imeCacheDef.getType());
        System.out.println("DEX_TARGET=" + entryMgrDexIdx + ":" + entryMgrDef.getType());
        if (jpPrimeDef != null) {
            System.out.println("DEX_TARGET=" + jpPrimeDexIdx + ":" + jpPrimeDef.getType());
        }
    }
}
