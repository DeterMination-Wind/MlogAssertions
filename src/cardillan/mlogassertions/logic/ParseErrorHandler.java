package cardillan.mlogassertions.logic;

import arc.Core;
import arc.func.Cons;
import arc.func.Cons2;
import arc.func.Prov;
import arc.struct.ObjectMap;
import arc.util.Log;
import cardillan.mlogassertions.Constants;
import cardillan.mlogassertions.MlogDevTools;
import cardillan.mlogassertions.auxiliary.AuxiliaryStore;
import cardillan.mlogassertions.data.LogMessages;
import mindustry.Vars;
import mindustry.core.World;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.logic.LAssembler;
import mindustry.logic.LVar;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.zip.InflaterInputStream;

import static cardillan.mlogassertions.MlogDevTools.s;
import static mindustry.Vars.world;

public class ParseErrorHandler {
    public static final int defaultHandlers = 0;
    public static final int schematicHandlers = 1;
    public static final int schematicAndMapHandlers = 2;

    private static final ObjectMap<LogicBlock, Cons2<LogicBuild, byte[]>> configHandlers = new ObjectMap<>();
    private static final ObjectMap<LogicBlock, Prov<Building>> buildTypes = new ObjectMap<>();

    public static void init() {
        Vars.content.blocks().each(b -> b instanceof LogicBlock, b -> {
            LogicBlock block = (LogicBlock) b;
            configHandlers.put(block, block.configurations.get(byte[].class));
            buildTypes.put(block, block.buildType);
            installHandler(block);
        });
    }

    public static void installHandlers() {
        Vars.content.blocks().each(b -> b instanceof LogicBlock, b -> installHandler((LogicBlock) b));
    }

    public static void installHandler(LogicBlock block) {
        int handling = Core.settings.getInt(Constants.parseErrorHandling, schematicAndMapHandlers);
        switch (handling) {
            case defaultHandlers -> {
                block.configurations.put(byte[].class, configHandlers.get(block));
                block.buildType = buildTypes.get(block);
            }
            case schematicHandlers -> {
                Cons2<LogicBuild, byte[]> handler = configHandlers.get(block);
                Cons2<LogicBuild, byte[]> newHandler = (LogicBuild build, byte[] data) -> {
                    handler.get(build, data);
                    validateCode(build, data);
                };

                block.configurations.put(byte[].class, newHandler);
                block.buildType = buildTypes.get(block);
            }
            case schematicAndMapHandlers -> {
                block.configurations.put(byte[].class, configHandlers.get(block));
                block.buildType = () -> new DevToolsLogicBuild(block);
            }
        }
    }

    public static void validateCode(LogicBuild build, byte[] data) {
        LogicBlock block = (LogicBlock) build.block;

        if (block.accessible() && build.executor.instructions.length == 0) {
            // Possible error, try parsing
            tryParse(data, build);
        }
    }

    private static void error(LogicBuild build, String code, String error) {
        MlogDevTools.debug("Error parsing processor code: " + error);
        AuxiliaryStore.store(build, AuxiliaryStore.indicatorData, d -> d.setParseError(true));
        AuxiliaryStore.store(build, AuxiliaryStore.loggingData, d -> d.faultyCode = code);
        String message = Core.bundle.format("mlogdevtools.parse.error.message", error);
        LogMessages.addSystemMessage(Log.LogLevel.err, build, message);
    }

    private static void tryParse(byte[] data, LogicBuild build) {
        String code = "";
        try (DataInputStream stream = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(data)))) {
            int version = stream.read();
            int bytelen = stream.readInt();
            if (bytelen > 102400) {
                throw new IOException(s("Malformed logic data! Length: " + bytelen));
            }

            byte[] bytes = new byte[bytelen];
            stream.readFully(bytes);
            code = new String(bytes, Vars.charset);
            LAssembler.read(code, build.block.privileged);
        } catch (Exception e) {
            error(build, code, e.getMessage());
        }
    }

    public static class DevToolsLogicBuild extends LogicBuild {
        private final LogicBlock block;

        public DevToolsLogicBuild(LogicBlock block) {
            block.super();
            this.block = block;
        }

        @Override
        public void updateCode(String str, boolean keep, Cons<LAssembler> assemble) {
            linkMap = null;
            if (str != null) {
                code = str;

                try {
                    //create assembler to store extra variables
                    LAssembler asm = LAssembler.assemble(str, block.privileged);

                    //store connections
                    for (LogicBlock.LogicLink link : links) {
                        link.valid = validLink(world.build(link.x, link.y));
                        if (link.valid) {
                            link.logicVar = asm.putConst(link.name, world.build(link.x, link.y));
                        }
                    }

                    //store link objects
                    executor.links = new Building[links.count(l -> l.valid)];
                    executor.linkIds.clear();

                    int index = 0;
                    for (LogicBlock.LogicLink link : links) {
                        if (link.valid) {
                            Building build = world.build(link.x, link.y);
                            executor.links[index++] = build;
                            if (build != null) executor.linkIds.add(build.id);
                        }
                    }

                    linksVar = asm.putConst("@links", executor.links.length);
                    asm.putConst("@ipt", block.instructionsPerTick);

                    Object oldUnit = null;

                    if (keep) {
                        oldUnit = executor.unit.objval;
                        //store any older variables
                        for (LVar var : executor.vars) {
                            if (!var.constant) {
                                LVar dest = asm.getVar(var.name);
                                if (dest != null && !dest.constant) {
                                    dest.set(var);
                                }
                            }
                        }
                    }

                    //inject any extra variables
                    if (assemble != null) {
                        assemble.get(asm);

                        if (oldUnit == null && asm.getVar("@unit") != null && asm.getVar("@unit").objval instanceof Unit u) {
                            oldUnit = u;
                        }
                    }

                    asm.getVar("@this").setconst(this);
                    asm.putConst("@thisx", World.conv(x));
                    asm.putConst("@thisy", World.conv(y));

                    executor.load(asm);
                    executor.unit.objval = oldUnit;
                    executor.unit.isobj = true;
                    if (!str.isEmpty()) {
                        AuxiliaryStore.process(this, AuxiliaryStore.indicatorData, d -> d.setParseError(false));
                    }
                } catch (Exception e) {
                    error(this, str,e.getMessage());
                    if (!Core.settings.getBool(Constants.parseErrorPreserve, true)) {
                        code = "";
                    }

                    //handle malformed code and replace it with nothing
                    executor.load(LAssembler.assemble("", block.privileged));
                }
            }
        }
    }
}
