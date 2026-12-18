// PROVENANCE: home-grown glue. Category: GLUE (build).
//
// Runs a SEQUENCE of ASM surgeons in a single JVM: each patcher launched
// separately cost ~0.7-1 s of JVM startup, i.e. most of the strip pass's
// ~28 s (14 launches). Each patcher's -D properties are set via
// System.setProperty BEFORE its first class load: correct because each
// patcher is invoked only ONCE per build and its static blocks reading the
// properties (e.g. PatchTeaVmGuards) initialize after the set.
//
// Usage: PatchBatchRunner (--patch <Main> --props k=v[,k=v...]|- --args a1[,a2...])+
// A patcher failure (exception/non-zero exit) = batch failure (order
// preserved, same loud semantics as the individual launches).

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

public final class PatchBatchRunner {

    public static void main(String[] args) throws Exception {
        List<String[]> specs = new ArrayList<>();   // {main, propsCsv, argsCsv}
        for (int i = 0; i < args.length; ) {
            if (!"--patch".equals(args[i])) throw new IllegalArgumentException("--patch expected: " + args[i]);
            String main = args[i + 1];
            if (!"--props".equals(args[i + 2])) throw new IllegalArgumentException("--props expected");
            String props = args[i + 3];
            if (!"--args".equals(args[i + 4])) throw new IllegalArgumentException("--args expected");
            String pargs = args[i + 5];
            specs.add(new String[]{main, props, pargs});
            i += 6;
        }
        // \u001F separator (unit separator): property VALUES contain commas
        // (factory.keep, formats) - a CSV would break.
        for (String[] spec : specs) {
            if (!"-".equals(spec[1]))
                for (String kv : spec[1].split("\u001F"))
                    System.setProperty(kv.substring(0, kv.indexOf('=')), kv.substring(kv.indexOf('=') + 1));
            String[] pargs = "-".equals(spec[2]) ? new String[0] : spec[2].split("\u001F");
            Method m = Class.forName(spec[0]).getMethod("main", String[].class);
            try {
                m.invoke(null, (Object) pargs);
            } catch (InvocationTargetException e) {
                System.err.println("PatchBatchRunner: failure " + spec[0]);
                if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
                throw e;
            }
        }
    }
}
