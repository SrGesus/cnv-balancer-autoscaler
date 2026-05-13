package pt.ulisboa.tecnico.cnv.javassist.tools;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javassist.CannotCompileException;
import javassist.CtBehavior;

public class ICount extends CodeDumper {

    /**
     * Number of executed basic blocks per thread.
     */
    private static Map<Long, Long> nblocks = new HashMap<>();

    /**
     * Number of executed methods per thread.
     */
    private static Map<Long, Long> nmethods = new HashMap<>();

    /**
     * Number of executed instructions per thread.
     */
    private static Map<Long, Long> ninsts = new HashMap<>();

    public ICount(List<String> packageNameList, String writeDestination) {
        super(packageNameList, writeDestination);
    }

    public static void incBasicBlock(int position, int length) {
        nblocks.merge(Thread.currentThread().threadId(), 1L, (v, l) -> v + l);
        ninsts.merge(Thread.currentThread().threadId(), Long.valueOf(length), (v, l) -> v + l);
    }

    public static void resetCount() {
        nmethods.put(Thread.currentThread().threadId(), 0L);
        nblocks.put(Thread.currentThread().threadId(), 0L);
        ninsts.put(Thread.currentThread().threadId(), 0L);
    }

    public static void incBehavior(String name) {
        nmethods.merge(Thread.currentThread().threadId(), 1L, (v, l) -> v + l);
    }

    public static void printStatistics() {
        System.out.println(String.format("[%s] Number of executed methods: %s", ICount.class.getSimpleName(), nmethods.get(Thread.currentThread().threadId())));
        System.out.println(String.format("[%s] Number of executed basic blocks: %s", ICount.class.getSimpleName(), nblocks.get(Thread.currentThread().threadId())));
        System.out.println(String.format("[%s] Number of executed instructions: %s", ICount.class.getSimpleName(), ninsts.get(Thread.currentThread().threadId())));
    }

    @Override
    protected void transform(CtBehavior behavior) throws Exception {
        super.transform(behavior);
        behavior.insertAfter(String.format("%s.incBehavior(\"%s\");", ICount.class.getName(), behavior.getLongName()));

        if (behavior.getName().equals("main")) {
            behavior.insertAfter(String.format("%s.printStatistics();", ICount.class.getName()));
        }
    }

    @Override
    protected void transform(BasicBlock block) throws CannotCompileException {
        super.transform(block);
        block.behavior.insertAt(block.line, String.format("%s.incBasicBlock(%s, %s);", ICount.class.getName(), block.getPosition(), block.getLength()));
    }

}
