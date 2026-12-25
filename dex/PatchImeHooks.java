import brut.androlib.mod.SmaliMod;
import com.android.tools.smali.baksmali.Adaptors.ClassDefinition;
import com.android.tools.smali.baksmali.BaksmaliOptions;
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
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

    private static String patchImeDefCache(String smali, String clsType) {
        return transformSingleMethod(
            smali,
            mBody -> mBody.contains("\"ImeDefCache.loadImeDefs\""),
            mBody -> {
                Pattern callPat = Pattern.compile(
                    "(invoke-virtual\\s+\\{[^}]+\\},\\s+L[^;]+;->f\\(Z\\)(L[^;]+;)\\s*" +
                    "(?:\\.line\\s+\\d+\\s*)*" +
                    "move-result-object\\s+(v\\d+)\\s*" +
                    "(?:(?::try_end_[^\\n]+|\\.catchall[^\\n]+|\\.line\\s+\\d+)\\s*)*)" +
                    "(invoke-static\\s+\\{\\},\\s+Landroid/os/Trace;->endSection\\(\\)V)"
                );
                Matcher cm = callPat.matcher(mBody);
                if (!cm.find()) {
                    throw new IllegalStateException("Missing f(Z) builder build anchor in " + clsType);
                }
                String mapType = cm.group(2);
                String resReg = cm.group(3);
                String scratch = "v0".equals(resReg) ? "v1" : "v0";
                String resLow = Integer.parseInt(resReg.substring(1)) <= 15 ? resReg : "v2";
                if (resLow.equals(scratch)) scratch = "v3";

                String hook =
                    "\n    move-object/from16 " + scratch + ", p1\n" +
                    (resLow.equals(resReg) ? "" : "    move-object/from16 " + resLow + ", " + resReg + "\n") +
                    "    invoke-static {" + scratch + ", " + resLow + "}, Lcom/custom/gboard/StudioSubtypeMux;->augmentImeDefMap(Landroid/content/Context;Ljava/util/Map;)Ljava/lang/Object;\n" +
                    "    move-result-object " + scratch + "\n" +
                    "    check-cast " + scratch + ", " + mapType + "\n" +
                    "    move-object/from16 " + resReg + ", " + scratch + "\n";

                return mBody.substring(0, cm.start(4)) + hook + mBody.substring(cm.start(4));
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
                Matcher hdrM = Pattern.compile("(\\.method [^\\n]+\\n\\s+\\.(?:registers|locals)\\s+(\\d+)(?:\\s+\\.param[^\\n]*\\n(?:\\s+\\.end param)?)*\\n)").matcher(mBody);
                if (!hdrM.find()) {
                    throw new IllegalStateException("Unable to locate header in variant label method of " + clsType);
                }
                int regs = Integer.parseInt(hdrM.group(2));
                if (regs < 5) {
                    throw new IllegalStateException("Insufficient registers (" + regs + ") in variant label method of " + clsType);
                }
                String hook =
                    "\n    move-object/from16 v0, p0\n" +
                    "    iget-object v0, v0, " + clsType + "->" + ctxField + ":Landroid/content/Context;\n" +
                    "    move-object/from16 v1, p1\n" +
                    "    invoke-static {v0, v1}, Lcom/custom/gboard/StudioSubtypeMux;->resolveVariantLabelForEntry(Landroid/content/Context;Ljava/lang/Object;)Ljava/lang/CharSequence;\n" +
                    "    move-result-object v0\n" +
                    "    if-eqz v0, :studio_lbl_miss\n" +
                    "    return-object v0\n" +
                    "    :studio_lbl_miss\n";
                return mBody.substring(0, hdrM.end(1)) + hook + mBody.substring(hdrM.end(1));
            },
            "Missing variant-label method in " + clsType
        );

        // 3. Hook initialization completion inside ONLY the method containing "Notify InputMethodEntryManager initialized"
        smali = transformSingleMethod(
            smali,
            mBody -> mBody.contains("\"Notify InputMethodEntryManager initialized\""),
            mBody -> {
                Matcher rm = Pattern.compile("\\.(?:registers|locals)\\s+(\\d+)").matcher(mBody);
                if (!rm.find() || Integer.parseInt(rm.group(1)) < 6) {
                    throw new IllegalStateException("Insufficient registers in initialized method of " + clsType);
                }
                Pattern putPat = Pattern.compile("(iput-boolean\\s+[vp]\\d+,\\s+[vp]\\d+,\\s+" + Pattern.quote(clsType) + "->[a-zA-Z0-9_$]+:Z)");
                Matcher pm = putPat.matcher(mBody);
                if (!pm.find()) {
                    throw new IllegalStateException("Missing initialized boolean put in " + clsType);
                }
                String regCall =
                    "\n    move-object/from16 v0, p0\n" +
                    "    iget-object v1, v0, " + clsType + "->" + ctxField + ":Landroid/content/Context;\n" +
                    "    invoke-static {v1, v0}, Lcom/custom/gboard/StudioSubtypeMux;->onEntryManagerReady(Landroid/content/Context;Ljava/lang/Object;)V\n";
                return mBody.substring(0, pm.end(1)) + regCall + mBody.substring(pm.end(1));
            },
            "Missing Notify InputMethodEntryManager initialized method in " + clsType
        );
        return smali;
    }

    private static String unfinalJapanesePrimeMethods(String smali) {
        String out = smali.replaceAll(
            "(?m)^\\.method public final (cF|e|eh|f|m)\\(",
            ".method public $1("
        );
        if (out.equals(smali)) {
            throw new IllegalStateException("Expected final lifecycle methods not found on JapanesePrimeKeyboard");
        }
        return out;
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
        for (int idx = 0; idx < inDexes.size(); idx++) {
            File f = inDexes.get(idx);
            var cont = DexFileFactory.loadDexContainer(f, ops);
            var df = cont.getEntry((String) cont.getDexEntryNames().get(0)).getDexFile();
            int cCount = df.classSection.size();
            for (int i = 0; i < cCount; i++) {
                ClassDef cd = (ClassDef) df.classSection.get(i);
                String tp = cd.getType();
                if (imeCacheDef == null && containsString(cd, "ImeDefCache.loadImeDefs")) {
                    imeCacheDef = cd;
                    imeCacheDexIdx = idx;
                }
                if (entryMgrDef == null && containsString(cd, "enableInputMethodEntries is called before initialized")) {
                    entryMgrDef = cd;
                    entryMgrDexIdx = idx;
                }
                if (jpPrimeDef == null && "Lcom/google/android/apps/inputmethod/libs/japanese/keyboard/JapanesePrimeKeyboard;".equals(tp)) {
                    jpPrimeDef = cd;
                    jpPrimeDexIdx = idx;
                }
            }
        }
        if (imeCacheDef == null || entryMgrDef == null) {
            throw new IllegalStateException("Failed to locate target classes: imeCache=" + imeCacheDef + " entryMgr=" + entryMgrDef);
        }

        String imeCacheSmali = patchImeDefCache(disassemble(imeCacheDef), imeCacheDef.getType());
        String entryMgrSmali = patchEntryManager(disassemble(entryMgrDef), entryMgrDef.getType());

        Path tmpDir = Files.createTempDirectory("ime_hooks_");
        try {
            File f1 = tmpDir.resolve("ImeCache.smali").toFile();
            File f2 = tmpDir.resolve("EntryMgr.smali").toFile();
            Files.write(f1.toPath(), imeCacheSmali.getBytes(StandardCharsets.UTF_8));
            Files.write(f2.toPath(), entryMgrSmali.getBytes(StandardCharsets.UTF_8));

            DexBuilder builder = new DexBuilder(new Opcodes(28, -1));
            if (!SmaliMod.assembleSmaliFile(f1, builder, 28)) {
                throw new IllegalStateException("Failed assembling " + imeCacheDef.getType());
            }
            if (!SmaliMod.assembleSmaliFile(f2, builder, 28)) {
                throw new IllegalStateException("Failed assembling " + entryMgrDef.getType());
            }
            if (jpPrimeDef != null) {
                String jpSmali = unfinalJapanesePrimeMethods(disassemble(jpPrimeDef));
                File f3 = tmpDir.resolve("JapanesePrimeKeyboard.smali").toFile();
                Files.write(f3.toPath(), jpSmali.getBytes(StandardCharsets.UTF_8));
                if (!SmaliMod.assembleSmaliFile(f3, builder, 28)) {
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
