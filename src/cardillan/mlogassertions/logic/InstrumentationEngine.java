package cardillan.mlogassertions.logic;

import arc.Core;
import arc.Events;
import arc.func.Cons;
import arc.func.Prov;
import arc.struct.ObjectMap;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Log;
import cardillan.mlogassertions.Accessor;
import cardillan.mlogassertions.MlogDevTools;
import cardillan.mlogassertions.auxiliary.AuxiliaryStore;
import cardillan.mlogassertions.data.*;
import cardillan.mlogassertions.ui.VarsDialog;
import mindustry.game.EventType;
import mindustry.logic.*;
import mindustry.logic.LExecutor.*;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Method;
import java.util.Arrays;

import static mindustry.logic.LStatements.*;

public class InstrumentationEngine {
    public static boolean syntaxHighlighting = true;

    static boolean initialized = false;
    static final ObjectMap<Class<?>, Field[]> varFields = new ObjectMap<>();
    static final ObjectMap<Class<?>, LCategory> categories = new ObjectMap<>();
    static final ObjectSet<Class<?>> noYielding = new ObjectSet<>();

    static Constructor<LParser> parserConstructor;
    static Method parseMethod;
    static boolean parserInitialized = false;

    public static void init() {
        try {
            parserConstructor = LParser.class.getDeclaredConstructor(String.class, boolean.class);
            parserConstructor.setAccessible(true);
            parserConstructor.newInstance("", false);       // try it out

            parseMethod = LParser.class.getDeclaredMethod("parse");
            parseMethod.setAccessible(true);

            parserInitialized = true;
        } catch (ReflectiveOperationException e) {
            MlogDevTools.err("Failed to initialize instrumentation.", e);
        }

        // Preload all known classes
        registerInstruction(ApplyEffectI.class, new ApplyStatusStatement());
        registerInstruction(ClientDataI.class, new ClientDataStatement());
        registerInstruction(ControlI.class, new ControlStatement());
        registerInstruction(CutsceneI.class, new CutsceneStatement());
        registerInstruction(DrawFlushI.class, new DrawFlushStatement());
        registerInstruction(DrawI.class, new DrawStatement());
        registerInstruction(EffectI.class, new EffectStatement());
        registerInstruction(EndI.class, new EndStatement());
        registerInstruction(ExplosionI.class, new ExplosionStatement());
        registerInstruction(FetchI.class, new FetchStatement());
        registerInstruction(FlushMessageI.class, new FlushMessageStatement(), true);
        registerInstruction(FormatI.class, new FormatStatement());
        registerInstruction(GetBlockI.class, new GetBlockStatement());
        registerInstruction(GetFlagI.class, new GetFlagStatement());
        registerInstruction(GetLinkI.class, new GetLinkStatement());
        registerInstruction(JumpI.class, new JumpStatement());
        registerInstruction(LocalePrintI.class, new LocalePrintStatement());
        registerInstruction(LookupI.class, new LookupStatement());
        registerInstruction(MakeMarkerI.class, new MakeMarkerStatement());
        registerInstruction(NoopI.class, new InvalidStatement());
        registerInstruction(OpI.class, new OperationStatement());
        registerInstruction(PackColorI.class, new PackColorStatement());
        registerInstruction(PlayMusicI.class, new PlayMusicStatement());
        registerInstruction(PlaySoundI.class, new PlaySoundStatement());
        registerInstruction(PrintCharI.class, new PrintCharStatement());
        registerInstruction(PrintFlushI.class, new PrintFlushStatement());
        registerInstruction(PrintI.class, new PrintStatement());
        registerInstruction(QueryI.class, new QueryStatement());
        registerInstruction(RadarI.class, new RadarStatement());
        registerInstruction(ReadI.class, new ReadStatement());
        registerInstruction(SelectI.class, new SelectStatement());
        registerInstruction(SenseI.class, new SensorStatement());
        registerInstruction(SenseWeatherI.class, new WeatherSenseStatement());
        registerInstruction(SetBlockI.class, new SetBlockStatement());
        registerInstruction(SetFlagI.class, new SetFlagStatement());
        registerInstruction(SetI.class, new SetStatement());
        registerInstruction(SetMarkerI.class, new SetMarkerStatement());
        registerInstruction(SetPropI.class, new SetPropStatement());
        registerInstruction(SetRateI.class, new SetRateStatement());
        registerInstruction(SetRuleI.class, new SetRuleStatement());
        registerInstruction(SetWeatherI.class, new WeatherSetStatement());
        registerInstruction(SpawnBulletI.class, new SpawnBulletStatement());
        registerInstruction(SpawnUnitI.class, new SpawnUnitStatement());
        registerInstruction(SpawnWaveI.class, new SpawnWaveStatement());
        registerInstruction(StopI.class, new StopStatement(), true);
        registerInstruction(SyncI.class, new SyncStatement());
        registerInstruction(UnitBindI.class, new UnitBindStatement());
        registerInstruction(UnitControlI.class, new UnitControlStatement());
        registerInstruction(UnitLocateI.class, new UnitLocateStatement());
        registerInstruction(UnpackColorI.class, new UnpackColorStatement());
        registerInstruction(WaitI.class, new WaitStatement(), true);
        registerInstruction(WriteI.class, new WriteStatement());

        Events.on(EventType.BlockBuildEndEvent.class, e -> {
            if (CustomGameRules.autoProfile && e.tile.build instanceof LogicBuild build) {
                startProfiling(build);
            }
        });

        initialized = true;
    }

    private static void registerInstruction(Class<? extends LInstruction> instructionClass, LStatement statement) {
        registerInstruction(instructionClass, statement, false);
    }

    private static void registerInstruction(Class<? extends LInstruction> instructionClass, LStatement statement, boolean yields) {
        if (!yields) noYielding.add(instructionClass);
        getVarFields(instructionClass);
        categories.put(instructionClass, statement.category());
    }

    public static void startInstructionSnapshots(LogicBuild build, int steps, Snapshot master) {
        getInstrumentation(build, true, instrumentation -> {
            instrumentation.snapshotSteps = Math.min(steps, SnapshotManager.maxSnapshots);
            instrumentation.master = master;
        });
    }

    public static Instrumentation getInstrumentation(LogicBuild build) {
        return getInstrumentation(build, false, instrumentation -> { });
    }

    public static Instrumentation startProfiling(LogicBuild build) {
        LogMessages.addSystemMessage(Log.LogLevel.info, build, Core.bundle.get("mlogdevtools.profiling.start"));
        return getInstrumentation(build, true, Instrumentation::startProfiling);
    }

    public static void stopProfiling(LogicBuild build) {
        getInstrumentation(build, false, instrumentation -> {
            LogMessages.addSystemMessage(Log.LogLevel.info, build, Core.bundle.get("mlogdevtools.profiling.stop"));
            instrumentation.stopProfiling();
        });
    }

    public static Instrumentation clearProfilingData(LogicBuild build) {
        return getInstrumentation(build, false, instrumentation -> {
            LogMessages.addSystemMessage(Log.LogLevel.info, build, Core.bundle.get("mlogdevtools.profiling.reset"));
            instrumentation.clearProfilingData();
        });
    }

    public static void remove(LogicBuild build) {
        AuxiliaryStore.remove(build, AuxiliaryStore.instrumentation);
    }

    static ParsedCode parse(String code, boolean privileged) {
        if (syntaxHighlighting && parserInitialized) {
            try {
                LParser parser = parserConstructor.newInstance(code, privileged);
                String[] tokens = Accessor.from(parser).access("tokens").get(String[].class);
                Prov<Integer> tok = Accessor.from(parser).access("tok").getter(Integer.class);
                InterceptingSeq seq = new InterceptingSeq(tokens, tok);
                Accessor.from(parser).access("statements").set(seq);

                parseMethod.invoke(parser);
                return seq.parsedCode;
            } catch (ReflectiveOperationException | Accessor.AccessException e) {
                MlogDevTools.err("Failed to parse code", e);
                return new ParsedCode();
            }
        } else {
            Seq<LStatement> statements = LAssembler.read(code, privileged);
            StringBuilder sbr = new StringBuilder();
            ParsedCode result = new ParsedCode();
            statements.each(s ->{
                sbr.setLength(0);
                s.write(sbr);
                String str = VarsDialog.escape(sbr.toString());
                result.normal.add(str);
                result.highlight.add(str);
            });
            return result;
        }
    }

    private static class InterceptingAssembler extends LAssembler {
        public final String[] tokens;
        public final LVar[] vars;

        public InterceptingAssembler(String[] tokens) {
            this.tokens = tokens;
            this.vars = new LVar[tokens.length];
        }

        public void prepare() {
            Arrays.fill(vars, null);
        }

        @Override
        public LVar var(String symbol) {
            LVar result = super.var(symbol);
            for (int i = 0; i < tokens.length; i++) {
                if (tokens[i] == symbol) {
                    vars[i] = result;
                    break;
                }
            }
            return result;
        }
    }

    private static class InterceptingSeq extends Seq<LStatement> {
        private final ParsedCode parsedCode = new ParsedCode();
        private final String[] tokens;
        private final Prov<Integer> tok;
        private final InterceptingAssembler assembler;
        StringBuilder sbNormal = new StringBuilder();
        StringBuilder sbHighlight = new StringBuilder();

        public InterceptingSeq(String[] tokens, Prov<Integer> tok) {
            this.tokens = tokens;
            this.tok = tok;
            this.assembler = new InterceptingAssembler(tokens);
        }

        @Override
        public Seq<LStatement> add(LStatement statement) {
            assembler.prepare();
            statement.build(assembler);

            sbNormal.append(tokens[0]);
            sbHighlight.append(opcode);
            sbHighlight.append(tokens[0]);

            int count = tok.get();
            int max = count - 1;
            while (max > 0 && assembler.vars[max] == null) max--;
            if (max <= 0) max = Integer.MAX_VALUE;

            String lastColor = null;
            for (int i = 1; i < count; i++) {
                String token = VarsDialog.escape(tokens[i]);
                char ch = token.charAt(0);
                boolean adjust = ch == '.' || ch == ':';

                sbNormal.append(' ');
                if (adjust) sbNormal.append(' ');
                sbNormal.append(token);

                sbHighlight.append("[] ");
                String color = findColor(tokens[i], assembler.vars[i], i > max);
                if (adjust && color == lastColor) sbHighlight.append(' ');
                sbHighlight.append(color);
                sbHighlight.append(token);

                lastColor = color;
            }

            parsedCode.normal.add(sbNormal.toString());
            parsedCode.highlight.add(sbHighlight.toString());
            sbNormal.setLength(0);
            sbHighlight.setLength(0);

            return super.add(statement);
        }
    }

    private static final String opcode = "[#56B4E9]";
    private static final String keyword = "[#80CBC4]";
    //private static final String string = "[#8FD99A]";
    private static final String string = "[#1FAB89]";
    private static final String literal = "[#F0B66D]";
    //private static final String builtin = "[#E6A0C4]";
    //private static final String builtin = "[#FF8585]";
    private static final String builtin = "[#F08080]";
    private static final String variable = "[#D4D4D4]";
    private static final String constant = "[#C792EA]";
    private static final String temporary = "[#A0A0A0]";

    private static String findColor(String token, LVar var, boolean superfluous) {
        if (var == null) {
            return superfluous ? temporary : keyword;
        } else if (token.charAt(0) == '"') {
            return string;
        } else if (var.constant) {
            return token.charAt(0) == '@' ? builtin : var.name.length() > token.length() ? literal : constant;
        } else {
            return ProcessorVars.isTemp(token) ? temporary : variable;
        }
    }

    private static Field[] getVarFields(Class<?> clazz) {
        Field[] fields = varFields.get(clazz);
        if (fields != null) return fields;

        fields = new Field[clazz.getDeclaredFields().length];
        int count = 0;

        for (Field field : clazz.getDeclaredFields()) {
            if (LVar.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                fields[count++] = field;
            }
        }

        fields = Arrays.copyOf(fields, count);
        varFields.put(clazz, fields);

        String[] names = new String[fields.length];
        for (int i = 0; i < fields.length; i++) names[i] = fields[i].getName();
        MlogDevTools.debug(clazz.getSimpleName() + Arrays.toString(names));

        return fields;
    }

    static LCategory getCategory(LInstruction instruction) {
        return categories.get(instruction.getClass(), LCategory.unknown);
    }

    static LVar[] getVars(LInstruction instruction, int reservedSpace) {
        if (instruction instanceof LogicInstructions.DevToolsInstruction ix) return ix.vars();

        try {
            Field[] fields = getVarFields(instruction.getClass());
            if (fields == null) return new LVar[0];

            LVar[] result = new LVar[reservedSpace + fields.length];
            for (int i = 0; i < fields.length; i++) {
                result[i + reservedSpace] = (LVar) fields[i].get(instruction);
            }
            return result;
        } catch (InaccessibleObjectException | SecurityException | IllegalAccessException e) {
            return new LVar[0];
        }
    }

    public static Instrumentation getInstrumentation(LogicBuild build, boolean instrument, Cons<Instrumentation> action) {
        if (!initialized || build.executor.instructions.length == 0 || !build.displayable()) return null;

        if (instrument) {
            return AuxiliaryStore.store(build, AuxiliaryStore.instrumentation, action);
        } else if (action != null) {
            return AuxiliaryStore.process(build, AuxiliaryStore.instrumentation, action);
        } else {
            return null;
        }
    }

    public static class ParsedCode {
        public final Seq<String> normal = new Seq<>();
        public final Seq<String> highlight = new Seq<>();
    }
}
