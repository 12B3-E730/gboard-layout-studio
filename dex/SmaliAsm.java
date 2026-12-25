import brut.androlib.mod.SmaliMod;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Minimal Smali -> DEX assembler backed by apktool.jar's bundled smali/dexlib2.
 * Usage: java -cp <dir_with_SmaliAsm.class>:<apktool.jar> SmaliAsm <api_level> <out_dex> <smali_dir_or_files...>
 */
public final class SmaliAsm {
    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("Usage: SmaliAsm <api_level> <out_dex> <smali_dir_or_files...>");
            System.exit(2);
        }
        int api = Integer.parseInt(args[0]);
        File outDex = new File(args[1]);
        File parent = outDex.getParentFile();
        if (parent != null) parent.mkdirs();

        DexBuilder builder = new DexBuilder(new Opcodes(api, -1));
        int count = 0;
        for (int i = 2; i < args.length; i++) {
            Path p = Paths.get(args[i]);
            if (Files.isDirectory(p)) {
                List<Path> files;
                try (Stream<Path> s = Files.walk(p)) {
                    files = s.filter(f -> f.toString().endsWith(".smali")).sorted().collect(Collectors.toList());
                }
                for (Path sf : files) {
                    if (!SmaliMod.assembleSmaliFile(sf.toFile(), builder, api)) {
                        throw new IllegalStateException("Failed assembling " + sf);
                    }
                    count++;
                }
            } else {
                if (!SmaliMod.assembleSmaliFile(p.toFile(), builder, api)) {
                    throw new IllegalStateException("Failed assembling " + p);
                }
                count++;
            }
        }
        if (outDex.exists()) outDex.delete();
        builder.writeTo(new FileDataStore(outDex));
        System.out.println("Assembled " + count + " smali file(s) -> " + outDex.getPath() + " (" + outDex.length() + " bytes)");
    }
}
