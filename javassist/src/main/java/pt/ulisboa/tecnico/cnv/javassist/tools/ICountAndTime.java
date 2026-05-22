package pt.ulisboa.tecnico.cnv.javassist.tools;

import java.util.List;
import java.util.Map;

import javassist.CannotCompileException;
import javassist.ClassPool;
import javassist.CtBehavior;

public class ICountAndTime extends CodeDumper {

    public static class Request {
        public final String workload;
        public final Map<String, String> params;
        public long nmethods = 0;
        public long nblocks = 0;
        public long ninsts = 0;
        public long ninsts_memory = 0;
        public final long startTime;

        Request(String workload, Map<String, String> params) {
            this.workload = workload;
            this.params = params;
            this.startTime = System.nanoTime();
        }

        public void inc(int length, int memory_insts) {
            nblocks++;
            ninsts += length;
            ninsts_memory += memory_insts;
        }

        public void incBehavior() {
            nmethods++;
        }
    }

    public static ThreadLocal<Request> requestThreadLocal = new ThreadLocal<Request>() {
        @Override
        protected Request initialValue() {
            return new Request("", null);
        }
    };

    public ICountAndTime(List<String> packageNameList, String writeDestination) {
        super(packageNameList, writeDestination);
    }

    public static void resetCount(String workload, Map<String, String> params) {
        requestThreadLocal.set(new Request(workload, params));
    }

    public static void printStatistics() {
        Request request = requestThreadLocal.get();
        System.out.println(String.format("%s,%s,%s,%s,%s,%s", request.workload, request.nmethods, request.nblocks,
                request.ninsts, request.ninsts_memory, System.nanoTime() - request.startTime));
    }

    @Override
    protected void transform(CtBehavior behavior) throws Exception {
        // System.out.println(behavior.getMethodInfo().getCodeAttribute().getCodeLength());
        if (behavior.getMethodInfo().getCodeAttribute().getCodeLength() > 30) {
            behavior.addLocalVariable("__ICountReq", ClassPool.getDefault().get(ICountAndTime.Request.class.getName()));
            behavior.insertBefore(
                    String.format("__ICountReq = (%s.Request)%s.%s.get();", ICountAndTime.class.getName(),
                            ICountAndTime.class.getName(), "requestThreadLocal"));

            super.transform(behavior);

            behavior.insertAfter("__ICountReq.incBehavior();");
        } else {
            System.out.println(
                    String.format("[%s] Skipping method %s with %s CodeLength", ICountAndTime.class.getSimpleName(),
                            behavior.getName(),
                            behavior.getMethodInfo().getCodeAttribute().getCodeLength()));
        }
    }

    @Override
    protected void transform(BasicBlock block) throws CannotCompileException {
        super.transform(block);
        int memory_insts = 0;
        byte[] bytecode = block.behavior.getMethodInfo().getCodeAttribute().getCode();
        for (int i = 0; i < block.getLength(); i++) {
            int opcode = bytecode[block.position + i] & 0xFF;
            if (ICount.MEMORY_OPCODES.contains(opcode)) {
                memory_insts++;
            }
        }

        block.behavior.insertAt(block.line, String.format("__ICountReq.inc(%s, %s);", block.getLength(), memory_insts));
    }
}
