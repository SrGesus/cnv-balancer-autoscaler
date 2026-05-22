package pt.ulisboa.tecnico.cnv.javassist.tools;

import java.util.List;
import java.util.Map;

import javassist.CannotCompileException;
import javassist.CtBehavior;

public class ITime extends CodeDumper {

    public static class Request {
        public final String workload;
        public final Map<String, String> params;
        public final long startTime;

        Request(String workload, Map<String, String> params) {
            this.workload = workload;
            this.params = params;
            this.startTime = System.nanoTime();
        }
    }

    public static ThreadLocal<Request> requestThreadLocal = new ThreadLocal<Request>() {
        @Override
        protected Request initialValue() {
            return new Request("", null);
        }
    };

    public ITime(List<String> packageNameList, String writeDestination) {
        super(packageNameList, writeDestination);
    }

    public static void resetCount(String workload, Map<String, String> params) {
        requestThreadLocal.set(new Request(workload, params));
    }

    public static void printStatistics() {
        Request request = requestThreadLocal.get();
        System.out.println(String.format("%s,%s", request.workload, System.nanoTime() - request.startTime));
    }

    @Override
    protected void transform(CtBehavior behavior) throws Exception {
        super.transform(behavior);
    }

    @Override
    protected void transform(BasicBlock block) throws CannotCompileException {
        super.transform(block);
    }
}
