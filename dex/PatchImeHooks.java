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

    private static String patchEntryManager(String smali, String clsType) {
        // 1. Find Context instance field (e.g. ".field public final j:Landroid/content/Context;")
        Matcher ctxFieldMatcher = Pattern.compile("\\.field\\s+(?:public|protected|private)?\\s*(?:final\\s+)?([a-zA-Z0-9_$]+):Landroid/content/Context;").matcher(smali);
        if (!ctxFieldMatcher.find()) {
            throw new IllegalStateException("Missing Context field in " + clsType);
        }
        String ctxField = ctxFieldMatcher.group(1);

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
                int tFieldCount = 0;
                int tFieldEnd = -1;
                java.util.List<String> matchedFields = new java.util.ArrayList<>();
                while (pm.find()) {
                    matchCount++;
                    singleEnd = pm.end(1);
                    String fname = pm.group(2);
                    matchedFields.add(fname);
                    if ("t".equals(fname)) {
                        tFieldCount++;
                        tFieldEnd = pm.end(1);
                    }
                }
                int insertAt;
                if (matchCount == 1) {
                    insertAt = singleEnd;
                } else if (matchCount == 0) {
                    throw new IllegalStateException("Missing initialized boolean put in " + clsType);
                } else if (tFieldCount == 1) {
                    insertAt = tFieldEnd;
                } else {
                    throw new IllegalStateException("Ambiguous initialized boolean puts in " + clsType + ": " + matchedFields);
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

    private static String unfinalJapanesePrimeMethods(String smali) {
        String[] required = {"cF", "e", "eh", "f", "m"};
        Pattern p = Pattern.compile("(?m)^\\.method (public|protected) final (cF|e|eh|f|m)\\(");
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

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: PatchImeHooks <out_hooks_dex> <in_dex_1> [<in_dex_2> ...]");
            System.err.println("   or: PatchImeHooks <classes_dex> <out_hooks_dex>");
            System.exit(2);
        }
        File outDex;
        java.util.List<File> inDexes = new java.util.ArrayList<>();
        if (args.length == 2) {
            inDexes.add(new File(args[0]));
            outDex = new File(args[1]);
        } else {
            outDex = new File(args[0]);
            for (int i = 1; i < args.length; i++) {
                inDexes.add(new File(args[i]));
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
        int targetApi = targetOpcodes.api > 0 ? targetOpcodes.api : 28;

        String imeCacheSmali = patchImeDefCache(disassemble(imeCacheDef), imeCacheDef.getType());
        String entryMgrSmali = patchEntryManager(disassemble(entryMgrDef), entryMgrDef.getType());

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
                String jpSmali = unfinalJapanesePrimeMethods(disassemble(jpPrimeDef));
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
