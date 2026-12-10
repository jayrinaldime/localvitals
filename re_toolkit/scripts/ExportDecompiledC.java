// Export decompiled C pseudocode, function index, JNI/exports, and strings from Ghidra headless.
// Usage: -postScript ExportDecompiledC.java <out_dir> [regex_filter]
//@category RE

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.util.regex.Pattern;

import ghidra.app.decompiler.DecompInterface;
import ghidra.app.decompiler.DecompileOptions;
import ghidra.app.decompiler.DecompileResults;
import ghidra.app.script.GhidraScript;
import ghidra.program.model.data.StringDataInstance;
import ghidra.program.model.listing.Data;
import ghidra.program.model.listing.DataIterator;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.FunctionIterator;
import ghidra.program.model.symbol.Symbol;
import ghidra.program.model.symbol.SymbolIterator;

public class ExportDecompiledC extends GhidraScript {

    @Override
    public void run() throws Exception {
        String[] args = getScriptArgs();
        if (args.length < 1) {
            println("Usage: ExportDecompiledC.java <out_dir> [function_regex]");
            return;
        }

        File outDir = new File(args[0]);
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new RuntimeException("Failed to create output directory: " + outDir);
        }

        Pattern filter = null;
        if (args.length >= 2 && !args[1].isEmpty()) {
            filter = Pattern.compile(args[1]);
        }

        DecompInterface decomp = new DecompInterface();
        DecompileOptions options = new DecompileOptions();
        decomp.setOptions(options);
        decomp.toggleCCode(true);
        decomp.toggleSyntaxTree(false);
        if (!decomp.openProgram(currentProgram)) {
            throw new RuntimeException("Failed to initialize decompiler for " + currentProgram.getName());
        }

        int totalFuncs = 0;
        int exportedFuncs = 0;
        int failedFuncs = 0;

        try (
            BufferedWriter funcIndex = new BufferedWriter(new FileWriter(new File(outDir, "functions.txt")));
            BufferedWriter jniWriter = new BufferedWriter(new FileWriter(new File(outDir, "jni_exports.txt")));
            BufferedWriter cWriter = new BufferedWriter(new FileWriter(new File(outDir, "decompiled.c")));
            BufferedWriter strWriter = new BufferedWriter(new FileWriter(new File(outDir, "strings.txt")))
        ) {
            cWriter.write("// Decompiled from: " + currentProgram.getName() + "\n");
            cWriter.write("// Language: " + currentProgram.getLanguageID() + "\n\n");

            SymbolIterator symIter = currentProgram.getSymbolTable().getAllSymbols(true);
            while (symIter.hasNext() && !monitor.isCancelled()) {
                Symbol sym = symIter.next();
                String name = sym.getName();
                if (sym.isExternalEntryPoint() || name.startsWith("Java_") || name.equals("JNI_OnLoad") || name.equals("JNI_OnUnload")) {
                    jniWriter.write(String.format("%s\t%s\t%s\n", sym.getAddress(), sym.getSymbolType(), name));
                }
            }

            DataIterator dataIter = currentProgram.getListing().getDefinedData(true);
            while (dataIter.hasNext() && !monitor.isCancelled()) {
                Data data = dataIter.next();
                if (data.hasStringValue()) {
                    StringDataInstance sdi = StringDataInstance.getStringDataInstance(data);
                    String val = sdi.getStringValue();
                    if (val != null && !val.isEmpty()) {
                        String escaped = val.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t");
                        strWriter.write(String.format("%s\t%s\n", data.getAddress(), escaped));
                    }
                }
            }

            FunctionIterator funcIter = currentProgram.getFunctionManager().getFunctions(true);
            while (funcIter.hasNext() && !monitor.isCancelled()) {
                Function func = funcIter.next();
                totalFuncs++;
                String name = func.getName();
                funcIndex.write(String.format("%s\t%d\t%s\n",
                    func.getEntryPoint(),
                    func.getBody().getNumAddresses(),
                    func.getPrototypeString(false, false)));

                if (func.isExternal() || func.isThunk()) {
                    continue;
                }
                if (filter != null && !filter.matcher(name).find()) {
                    continue;
                }

                DecompileResults res = decomp.decompileFunction(func, 30, monitor);
                if (res != null && res.decompileCompleted() && res.getDecompiledFunction() != null) {
                    cWriter.write("// ============================================================\n");
                    cWriter.write("// Function: " + name + " @ " + func.getEntryPoint() + "\n");
                    cWriter.write("// ============================================================\n");
                    cWriter.write(res.getDecompiledFunction().getC());
                    cWriter.write("\n");
                    exportedFuncs++;
                } else {
                    failedFuncs++;
                    cWriter.write("// [FAILED] " + name + " @ " + func.getEntryPoint() + "\n\n");
                }
            }
        } finally {
            decomp.dispose();
        }

        println(String.format("ExportDecompiledC complete: total=%d exported=%d failed=%d -> %s",
            totalFuncs, exportedFuncs, failedFuncs, outDir.getAbsolutePath()));
    }
}
