package pt.ulisboa.tecnico.cnv.javassist.tools;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javassist.CannotCompileException;
import javassist.CtBehavior;
import javassist.bytecode.CodeAttribute;
import javassist.bytecode.Opcode;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;  

public class ICount extends CodeDumper {

    // List of JVM bytecode instructions considered memory instructions for this
    // tool
    private static final Set<Integer> MEMORY_OPCODES = Set.of(
            // // Field access
            Opcode.GETFIELD, Opcode.PUTFIELD, Opcode.GETSTATIC, Opcode.PUTSTATIC,
            // Array access
            Opcode.AALOAD, Opcode.AASTORE, Opcode.BALOAD, Opcode.BASTORE, Opcode.CALOAD, Opcode.CASTORE,
            Opcode.DALOAD, Opcode.DASTORE, Opcode.FALOAD, Opcode.FASTORE, Opcode.IALOAD, Opcode.IASTORE,
            Opcode.LALOAD, Opcode.LASTORE, Opcode.SALOAD, Opcode.SASTORE,
            // Object creation
            Opcode.NEW, Opcode.NEWARRAY, Opcode.ANEWARRAY, Opcode.MULTIANEWARRAY,
            // Local variable access (stack operations)
            Opcode.ALOAD, Opcode.ASTORE, Opcode.DLOAD, Opcode.DSTORE, Opcode.FLOAD, Opcode.FSTORE,
            Opcode.ILOAD, Opcode.ISTORE, Opcode.LLOAD, Opcode.LSTORE);

    public static class Request {
        String workload;
        Map<String, String> params;
        long nmethods = 0;
        long nblocks = 0;
        long ninsts = 0;
        long ninsts_memory = 0;

        Request(String workload, Map<String, String> params) {
            this.workload = workload;
            this.params = params;
        }
    }

    private static Map<Long, Request> requestByThread = new HashMap<>();

    public ICount(List<String> packageNameList, String writeDestination) {
        super(packageNameList, writeDestination);
    }

    public static void incBasicBlock(int position, int length, int memory_insts) {
        Request request = requestByThread.get(Thread.currentThread().getId());
        if (request != null) {
            request.nblocks++;
            request.ninsts += length;
            request.ninsts_memory += memory_insts;
        }
    }

    public static void resetCount(String workload, Map<String, String> params) {
        requestByThread.put(Thread.currentThread().getId(), new Request(workload, params));
    }

    public static void incBehavior(String name) {
        Request request = requestByThread.get(Thread.currentThread().getId());
        if (request != null) {
            request.nmethods++;
        }
    }

    public static void printStatistics() {
        Request request = requestByThread.get(Thread.currentThread().getId());
        if (request != null) {
            System.out.println(String.format("[%s] Finished Request: %s %s", ICount.class.getSimpleName(),
                    request.workload, request.params));
            System.out.println(String.format("[%s] Number of executed methods: %s", ICount.class.getSimpleName(),
                    request.nmethods));
            System.out.println(String.format("[%s] Number of executed basic blocks: %s", ICount.class.getSimpleName(),
                    request.nblocks));
            System.out.println(String.format("[%s] Number of executed instructions: %s", ICount.class.getSimpleName(),
                    request.ninsts));
            System.out.println(
                    String.format("[%s] Number of executed memory instructions: %s", ICount.class.getSimpleName(),
                            request.ninsts_memory));
            
            File log = new File("../metrics-log");
            try {
                if(log.exists()==false){
                    log.createNewFile();
                }
                PrintWriter out = new PrintWriter(new FileWriter(log, true));
                out.append(String.format("[%s] Finished Request: %s %s", ICount.class.getSimpleName(),
                    request.workload, request.params));
                out.append(String.format("[%s] Number of executed methods: %s\n", ICount.class.getSimpleName(),
                    request.nmethods));
                out.append(String.format("[%s] Number of executed basic blocks: %s\n", ICount.class.getSimpleName(),
                    request.nblocks));
                out.append(String.format("[%s] Number of executed instructions: %s\n", ICount.class.getSimpleName(),
                    request.ninsts));
                out.append(
                        String.format("[%s] Number of executed memory instructions: %s\n", ICount.class.getSimpleName(),
                                request.ninsts_memory));
                out.close(); 
            } catch (IOException e) {
                System.out.println("An error occurred while writing metrics to file.");
                e.printStackTrace();
            }
        }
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
        int memory_insts = 0;
        byte[] bytecode = block.behavior.getMethodInfo().getCodeAttribute().getCode();
        for (int i = 0; i < block.getLength(); i++) {
            int opcode = bytecode[block.position + i] & 0xFF;
            if (MEMORY_OPCODES.contains(opcode)) {
                memory_insts++;
            }
        }
        block.behavior.insertAt(block.line, String.format("%s.incBasicBlock(%s, %s, %s);", ICount.class.getName(),
                block.getPosition(), block.getLength(), memory_insts));
    }

}
