package cardillan.mlogassertions.logic;

import arc.graphics.Color;
import arc.struct.Seq;
import cardillan.mlogassertions.auxiliary.AuxiliaryData;
import cardillan.mlogassertions.data.CustomGameRules;
import cardillan.mlogassertions.data.Snapshot;
import cardillan.mlogassertions.data.SnapshotManager;
import mindustry.logic.*;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.util.Arrays;
import java.util.BitSet;

public class Instrumentation implements AuxiliaryData {
    public static final String UNKNOWN_INSTRUCTION = "unknown instruction";

    public static boolean stopProfilingOnStop = true;

    public final LExecutor executor;

    // Profiling: constant data
    public final int maxInstructionScale;
    public final LExecutor.LInstruction[] instructions;
    public final String[] source;
    public final Color[] colors;
    public final int size;

    // Profiling: live data
    public boolean profiling = false;
    public final BitSet covered;
    public final int[] branching;
    public final int[] steps;
    public final double[] time;
    public int coverage = 0;
    public int maxSteps = 0;
    public int totalSteps = 0;
    public double maxTime = 0;
    public double totalTime = 0;
    public double lostQuota = 0;

    // Snapshotting
    public Snapshot master;
    public int snapshotSteps = 0;

    // instruction formatting
    private StringBuilder sbr = new StringBuilder();
    private LAssembler asm = new LAssembler();

    public Instrumentation(Senseable object) {
        this.executor = ((LogicBuild)object).executor;
        this.size = executor.instructions.length;
        this.instructions = executor.instructions;
        this.maxInstructionScale = ((LogicBlock)executor.build.block).maxInstructionScale;

        this.covered = new BitSet(size);
        this.branching = new int[size];
        this.steps = new int[size];
        this.time = new double[size];
        this.colors = new Color[size];
        this.source = new String[size];

        // Parsing only serves to obtain a source code for each instruction
        // It is not possible to retrieve the source code from individual LInstruction instances
        Seq<LStatement> parsedSeq = LAssembler.read(executor.build.code, executor.privileged);

        for (int i = 0; i < instructions.length; i++) {
            LExecutor.LInstruction instruction = instructions[i];
            source[i] = i < parsedSeq.size ? printInstruction(parsedSeq.get(i)) : UNKNOWN_INSTRUCTION;
            colors[i] = InstrumentationEngine.getCategory(instruction).color.cpy().mul(0.8f);
            branching[i] = instruction instanceof LExecutor.JumpI ? 0 : -1;
            instructions[i] = instrument(instruction);
        }

        sbr = null;
        asm = null;
    }

    @Override
    public AuxiliaryData reset(Senseable object) {
        LogicBuild build = (LogicBuild) object;
        if (instructions == build.executor.instructions) return this;

        Instrumentation instrumentation = new Instrumentation(build);
        instrumentation.profiling = CustomGameRules.autoProfile || profiling;
        return instrumentation;
    }

    public void startProfiling() {
        profiling = true;
    }

    public void stopProfiling() {
        profiling = false;
    }

    public void clearProfilingData() {
        Arrays.fill(steps, 0);
        Arrays.fill(time, 0f);
        for (int i = 0; i < branching.length; i++) branching[i] = Math.min(branching[i], 0);
        covered.clear();
        coverage = 0;
        maxSteps = 0;
        totalSteps = 0;
        maxTime = 0;
        totalTime = 0;
        lostQuota = 0;
    }

    private void recordStep(LExecutor exec, int index) {
        if (profiling && index >= 0 && index < steps.length) {
            // Without yielding, there's never a difference
            totalSteps++;
            totalTime++;

            if (steps[index] == 0) coverage++;
            int updatedSteps = ++steps[index];
            time[index] = updatedSteps;

            maxSteps = Math.max(updatedSteps, maxSteps);
            maxTime = Math.max(updatedSteps, maxTime);
            if (branching[index] >= 0 && (int) (exec.counter.numval) != index + 1) branching[index]++;
        }
    }

    private void recordStepWithYielding(LExecutor exec, int index) {
        if (profiling && index >= 0 && index < steps.length) {
            if (!covered.get(index)) {
                covered.set(index);
                coverage++;
            }

            boolean step = true;
            double curTime = 1f;
            if (exec.yield) {
                // Yielding: account for possibly lost execution quota
                LogicBuild build = exec.build;
                double futureAccumulator = build.accumulator + build.edelta() * build.ipt;
                double loss = futureAccumulator - maxInstructionScale * build.ipt;
                curTime = Math.max(0, loss);
                lostQuota += curTime;

                // Detect wait 0: the instruction yields, but makes a step
                int newCounter = (int) (exec.counter.numval);
                step = newCounter != index;
            }

            if (step) {
                totalSteps++;
                int updatedSteps = ++steps[index];
                if (updatedSteps > maxSteps) maxSteps = updatedSteps;
            }

            if (curTime > 0) {
                totalTime += curTime;
                double updatedTime = time[index] += curTime;
                if (updatedTime > maxTime) maxTime = updatedTime;
            }
        }
    }

    private void createSnapshot(int index, LVar[] vars) {
        String text = index >= 0 && index < source.length ? source[index] : UNKNOWN_INSTRUCTION;
        Snapshot snapshot = SnapshotManager.create(executor.build, SnapshotType.recording, index + ": " + text, vars);
        if (snapshot != null) {
            master.recording().add(snapshot);
            SnapshotManager.register(snapshot);
        }
    }

    private InstrumentedInstruction instrument(LExecutor.LInstruction instruction) {
        // Repeated instrumentation shouldn't happen, but if it does, we need to handle it gracefully.
        if (instruction instanceof InstrumentedInstruction ix) instruction = ix.instruction();
        boolean noYields = InstrumentationEngine.noYielding.contains(instruction.getClass())
                || instruction instanceof LogicInstructions.DevToolsInstruction ix && !ix.yields();

        return instruction instanceof LExecutor.WaitI wait ? new InstrumentedWait(wait)
                : noYields ? new BasicInstrumentedInstruction(instruction) : new YieldingInstrumentedInstruction(instruction);
    }

    private String printInstruction(LStatement statement) {
        sbr.setLength(0);
        statement.write(sbr);
        return sbr.toString();
    }

    private String printInstructionHighlight(LStatement statement) {
        sbr.setLength(0);
        sbr.append("[#61AFEF]");
        statement.write(sbr);

        int pos = 0;
        while ((pos = sbr.indexOf("\t", pos)) >= 0) {
            sbr.setCharAt(pos, ' ');
            pos++;
        }

        pos = 1;
        while ((pos = sbr.indexOf("[", pos)) >= 0) {
            sbr.insert(pos, '[');
            pos += 2;
        }

        pos = sbr.indexOf(" ");
        while (pos > 0) {
            while (pos < sbr.length() && sbr.charAt(pos) == ' ') pos++;
            if (pos >= sbr.length()) break;

            if (sbr.charAt(pos) == '"') {
                sbr.insert(pos, "[#E5C07B]");
                pos = string(pos + 9);
            } else {
                String token = token(pos);
                if (token == null || token.isEmpty()) break;
                LVar var = asm.var(token);
                if (var.constant) {
                    sbr.insert(pos, token.charAt(0) == '@' ? "[#1FAB89]" : var.isobj ? "[#7F848E]" : "[#D19A66]");
                } else {
                    // variable
                    sbr.insert(pos, "[#00C897]");
                }
                pos += token.length() + 9;
            }
        }

        return sbr.toString();
    }

    private String token(int pos) {
        int from = pos;
        while (pos < sbr.length() && sbr.charAt(pos) != ' ') pos++;
        return sbr.substring(from, pos);
    }

    private int string(int pos) {
        int from = pos;
        while(++pos < sbr.length()) {
            char c = sbr.charAt(pos);
            if (c != '\\' || pos + 1 >= sbr.length() || sbr.charAt(pos + 1) != 'n' && sbr.charAt(pos + 1) != '"' && sbr.charAt(pos + 1) != '\\') {
                if (c == '\\' && pos + 1 < sbr.length() && sbr.charAt(pos + 1) == 'u') {
                    if (pos + 5 >= sbr.length()) return sbr.length();
                    pos += 5;
                } else {
                    if (c == '\n') return sbr.length();
                    if (c == '"') break;
                }
            } else {
                ++pos;
            }
        }

        return pos;
    }

    public interface InstrumentedInstruction extends LExecutor.LInstruction {
        LExecutor.LInstruction instruction();
    }

    private class BasicInstrumentedInstruction implements InstrumentedInstruction {
        LExecutor.LInstruction instruction;
        boolean implicitUnit;
        LVar[] vars = null;

        public BasicInstrumentedInstruction(LExecutor.LInstruction instruction) {
            this.instruction = instruction;
            this.implicitUnit = instruction instanceof LExecutor.UnitBindI
                    || instruction instanceof LExecutor.UnitControlI
                    || instruction instanceof LExecutor.UnitLocateI;
        }

        @Override
        public LExecutor.LInstruction instruction() {
            return instruction;
        }

        public LVar[] vars() {
            if (vars == null) {
                vars = InstrumentationEngine.getVars(instruction, implicitUnit ? 1 : 0);
                if (implicitUnit) vars[0] = executor.unit;
            }
            return vars;
        }

        @Override
        public void run(LExecutor exec) {
            int index = (int) (exec.counter.numval - 1);
            instruction.run(exec);
            recordStep(exec, index);

            if (snapshotSteps > 0) {
                snapshotSteps--;
                createSnapshot(index, vars());
            }

            if (exec.stop && stopProfilingOnStop) {
                profiling = false;
                snapshotSteps = 0;
            }
        }
    }

    private class YieldingInstrumentedInstruction implements InstrumentedInstruction {
        LExecutor.LInstruction instruction;
        LVar[] vars = null;

        public YieldingInstrumentedInstruction(LExecutor.LInstruction instruction) {
            this.instruction = instruction;
        }

        @Override
        public LExecutor.LInstruction instruction() {
            return instruction;
        }

        public LVar[] vars() {
            if (vars == null) vars = InstrumentationEngine.getVars(instruction, 0);
            return vars;
        }

        @Override
        public void run(LExecutor exec) {
            int index = (int) (exec.counter.numval - 1);
            instruction.run(exec);
            recordStepWithYielding(exec, index);

            if (snapshotSteps > 0) {
                snapshotSteps--;
                createSnapshot(index, vars());
            }

            if (exec.stop && stopProfilingOnStop) {
                profiling = false;
                snapshotSteps = 0;
            }
        }
    }

    private class InstrumentedWait extends LExecutor.WaitI implements InstrumentedInstruction {
        LExecutor.WaitI instruction;
        LVar[] vars = null;

        public InstrumentedWait(LExecutor.WaitI instruction) {
            this.instruction = instruction;
            this.value = instruction.value;
            this.curTime = instruction.curTime;
        }

        public LExecutor.WaitI instruction() {
            return instruction;
        }

        public LVar[] vars() {
            if (vars == null) vars = InstrumentationEngine.getVars(instruction, 0);
            return vars;
        }

        @Override
        public void run(LExecutor exec) {
            int index = (int) (exec.counter.numval - 1);
            instruction.run(exec);
            recordStepWithYielding(exec, index);

            curTime = instruction.curTime;
            if (curTime == 0 && snapshotSteps > 0) {
                snapshotSteps--;
                createSnapshot(index, vars());
            }
        }
    }
}
