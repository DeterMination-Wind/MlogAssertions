package cardillan.mlogassertions.ui;

import arc.Core;
import arc.Events;
import arc.func.Prov;
import arc.graphics.Color;
import arc.graphics.g2d.*;
import arc.math.geom.Rect;
import arc.scene.ui.layout.Scl;
import arc.struct.FloatSeq;
import arc.struct.ObjectMap;
import arc.util.Align;
import arc.util.pooling.Pools;
import cardillan.mlogassertions.Constants;
import cardillan.mlogassertions.Settings;
import cardillan.mlogassertions.auxiliary.AuxiliaryData;
import cardillan.mlogassertions.auxiliary.AuxiliaryStore;
import cardillan.mlogassertions.data.MapIndex;
import cardillan.mlogassertions.logic.Instrumentation;
import cardillan.mlogassertions.logic.LogicInstructions;
import mindustry.Vars;
import mindustry.content.Fx;
import mindustry.core.GameState;
import mindustry.game.EventType;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.logic.LExecutor;
import mindustry.logic.Senseable;
import mindustry.ui.Fonts;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import static arc.Core.camera;
import static arc.Core.settings;
import static cardillan.mlogassertions.MlogDevTools.s;
import static mindustry.Vars.tilesize;

public class MapIndicators {
    public static int minWaitTimeUpdate = 1000;
    public static int processorUpdatesPerTick = 50;
    public static int warnEffectFrequency = 0;
    public static boolean indicateStopped = true;
    public static boolean showUpdateOrder = false;
    public static float layer = Layer.darkness + 1;
    public static float waitLayer = Layer.turret + 1;
    public static float textWidth = 110f;

    // Color of the displayed text/warning effect
    static final Color color = Color.coral;

    // Camera bounds
    private static final Rect cameraBounds = new Rect();
    private static final Rect narrowBounds = new Rect();
    private static final Rect wideBounds = new Rect();
    private static final Rect hitbox = new Rect();

    // Active messages
    static final ObjectMap<LogicBuild, String> blocks = new ObjectMap<>();

    // The breakpoint context
    static LogicBuild breakpointProc;
    static IndicatorData breakpointMessage;
    static final FloatSeq accumulators = new FloatSeq();

    // The next time the effect should be run (game time)
    static double nextWarnEffect = 0;

    public static void init() {
        Events.on(EventType.ResetEvent.class, e -> nextWarnEffect = 0);
        Events.on(EventType.WorldLoadEndEvent.class, e -> nextWarnEffect = 0);

        Events.on(EventType.StateChangeEvent.class, e -> {
            if (e.from == GameState.State.paused) {
                breakpointProc = null;
                reattachCamera();
            }
        });

        Events.run(EventType.Trigger.drawOver, () -> {
            checkBlocks();

            camera.bounds(cameraBounds);
            narrowBounds.set(cameraBounds);
            narrowBounds.grow(tilesize * 2f);
            wideBounds.set(cameraBounds);
            wideBounds.grow(tilesize * 10f);

            AuxiliaryStore.each(AuxiliaryStore.indicatorData, MapIndicators::draw);
            if (breakpointProc != null) {
                draw(breakpointProc, breakpointMessage);
            }

            if (showUpdateOrder) {
                for (int i = 0; i < MapIndex.processors.size; i++) {
                    drawOrder(MapIndex.processors.get(i), i + 1);
                }
            }
        });

        // Reattach the camera if the game was closed while paused
        reattachCamera();
    }

    private static void reattachCamera() {
        if (Core.settings.getBool(Constants.detachCamera)) {
            Core.settings.put(Constants.detachCamera, false);
            Core.settings.put(Constants.reattachCamera, true);
        }
    }

    public static void setMessage(LogicBuild block, Prov<String> message) {
        AuxiliaryStore.store(block, AuxiliaryStore.indicatorData, r -> {
            if (r.text == null) {
                String str = message.get();
                r.setText(str == null ? s("<error>") : str);

                // Just this once
                if (warnEffectFrequency == 0) effect(block);
            }
        });
    }

    public static void breakpoint(LogicBuild processor, String message) {
        // No breakpoint in multiplayer
        if (Vars.net.active()) return;

        Vars.state.set(GameState.State.paused);

        if (Settings.detachCameraOnBreakpoint()) {
            settings.put(Constants.reattachCamera, !settings.getBool(Constants.detachCamera, false));
            settings.put(Constants.detachCamera, true);
        }
        Core.camera.position.set(processor.getX(), processor.getY());

        // Clear all accumulators
        accumulators.clear();
        MapIndex.processors.each(b -> {
            accumulators.add(b.accumulator);
            b.accumulator = 0;
        });

        // Restore all accumulators right after the update has finished
        Core.app.post(() -> {
            for (int i = 0; i < accumulators.size; i++) {
                MapIndex.processors.get(i).accumulator += accumulators.get(i);
            }
        });

        breakpointProc = processor;
        breakpointMessage = new IndicatorData(processor);
        breakpointMessage.text = message;
        blocks.remove(processor);
    }

    public static void reset(LogicBuild block) {
        IndicatorData data = AuxiliaryStore.get(block, AuxiliaryStore.indicatorData);
        if (data != null && !data.parseError) {
            AuxiliaryStore.remove(block, AuxiliaryStore.indicatorData);
        }
    }

    private static void effect(LogicBuild block) {
        Fx.unitCapKill.at(block.getX(), block.getY(), 10f, color);
    }

    static int checkIndex;
    static double totalUpdates = 0;
    static boolean runWarnEffect;

    private static void checkBlocks() {
        // Do not lose fractional values of updates at high FPS
        // Throttle down on low FPS
        totalUpdates += Math.min(Core.graphics.getDeltaTime() * 60, 5) * processorUpdatesPerTick;
        long updates = (long) totalUpdates;
        totalUpdates -= updates;

        if (MapIndex.processors.size <= updates) {
            MapIndex.processors.each(MapIndicators::check);
        } else {
            for (int i = 0; i < updates; i++) {
                if (checkIndex >= MapIndex.processors.size) checkIndex = 0;
                check(MapIndex.processors.get(checkIndex++));
            }
        }

        // Should spawn warning effects during this update?
        if (warnEffectFrequency > 0 && nextWarnEffect < Vars.state.tick) {
            runWarnEffect = true;
            nextWarnEffect = Vars.state.tick + 60 * warnEffectFrequency;
        } else {
            runWarnEffect = false;
        }
    }

    private static void check(LogicBuild block) {
        if (block.tile.build != block) {
            return;
        } else if (block.executor == null || block.executor.counter == null) {
            // Not yet ready
            AuxiliaryStore.remove(block, AuxiliaryStore.indicatorData);
            return;
        }

        int ix = (int) block.executor.counter.numval;
        LExecutor.LInstruction[] instructions = block.executor.instructions;

        if (ix >= 0 && ix < instructions.length) {
            LExecutor.LInstruction instruction = instructions[ix];
            if (instruction instanceof Instrumentation.InstrumentedInstruction instr) instruction = instr.instruction();

            if (instruction instanceof LogicInstructions.DevToolsInstruction) {
                // These are handled in the instruction itself
                return;
            }
            if (instruction instanceof LExecutor.StopI && indicateStopped) {
                setMessage(block, () -> Core.bundle.format("assertions.stoppedAt", ix));
                return;
            }

            if (minWaitTimeUpdate > 0 && instruction instanceof LExecutor.WaitI wait && 1000 * wait.value.num() >= minWaitTimeUpdate) {
                AuxiliaryStore.store(block, AuxiliaryStore.indicatorData, r -> r.setWait(wait));
                return;
            }
        }

        reset(block);
    }

    private static void draw(Senseable object, IndicatorData data) {
        LogicBuild block = (LogicBuild) object;
        String message = data.parseError ? Core.bundle.get("mlogdevtools.parse.error") : data.text;
        if (block.tile.build != block) {
            return;
        }

        // No processing when out of bounds
        block.hitbox(hitbox);
        if (!wideBounds.overlaps(hitbox)) return;

        // This is a wait indication
        if (data.wait != null) {
            if (data.wait.curTime > 0 || data.curTime == 0 && narrowBounds.overlaps(hitbox)) {
                drawWait(block, data.wait);
            }
            return;
        }

        if (runWarnEffect) {
            effect(block);
        }

        float x = block.getX();
        float y = block.getY() + (block.block.size * tilesize/2f + 1.5f);

        Draw.z(layer);
        float z = Drawf.text();

        Font font = Fonts.outline;
        GlyphLayout l = Pools.obtain(GlyphLayout.class, GlyphLayout::new);
        boolean ints = font.usesIntegerPositions();
        font.getData().setScale(1 / 4f / Scl.scl(1f));
        font.setUseIntegerPositions(false);

        l.setText(font, message, color, textWidth, Align.left, true);

        Draw.color();
        font.setColor(color);
        font.draw(message, x - l.width/2f, y + l.height, textWidth, Align.left, true);
        font.setUseIntegerPositions(ints);
        font.getData().setScale(1f);
        Draw.z(z);

        Pools.free(l);
    }

    private static void drawWait(LogicBuild block, LExecutor.WaitI wait) {
        int sides = 60;
        float total = (float) wait.value.num();
        float current = wait.curTime;
        float arc = current / total;

        float x = block.getX();
        float y = block.getY();

        Draw.z(waitLayer);
        float z = Drawf.text();
        int blockSize = block.tile.block().size;
        if (arc > 0.01) {
            Draw.color(Color.white);
            Fill.arc(x, y, blockSize * 2.1f - 0.5f, arc, 90 - 360f * arc, sides);
        }
        Draw.color(Color.white);
        Lines.stroke((blockSize + 1) * 0.25f);
        Lines.poly(x, y, sides, block.tile.block().size * 2.5f);
        Draw.z(z);
    }

    private static final float[] widths = new float[20];

    private static void drawOrder(LogicBuild block, int index) {
        // No processing when out of bounds
        block.hitbox(hitbox);
        if (!cameraBounds.overlaps(hitbox)) return;
        String str = String.valueOf(index);

        float blockSize = block.block.size * tilesize - 0.5f;

        float x = block.getX();
        float y = block.getY();

        Draw.z(layer);
        float z = Drawf.text();

        Font font = Fonts.outline;
        GlyphLayout l = Pools.obtain(GlyphLayout.class, GlyphLayout::new);
        boolean ints = font.usesIntegerPositions();
        font.getData().setScale(1 / 4f / Scl.scl(1f));
        font.setUseIntegerPositions(false);

        float width = widths[str.length()];
        if (width == 0) {
            String str0 = "0".repeat(str.length());
            l.setText(font, str0, color, textWidth, Align.left, true);
            widths[str.length()] = width = l.width;
        }

        if (width > blockSize) {
            font.getData().setScale(1 / 4f / Scl.scl(1f) * (blockSize / width));
        }

        l.setText(font, str, color, textWidth, Align.left, true);

        float hoffset = switch ((int) block.block.size) {
            case 1 -> index <= 9 ? 0 : block.tile.x % 2 == 0 ? -1f : 1f;
            case 2 -> index <= 999 ? 0 : (block.tile.x / 2) % 2 == 0 ? -1.5f : 1.5f;
            default -> 0;
        };

        Draw.color();
        font.setColor(Color.white);
        font.draw(str, x - l.width/2f, y + hoffset + l.height/2f, textWidth, Align.left, true);
        font.setUseIntegerPositions(ints);
        font.getData().setScale(1f);
        Draw.z(z);

        Pools.free(l);
    }

    public static class IndicatorData implements AuxiliaryData {
        String text;
        LExecutor.WaitI wait;
        float curTime;
        boolean parseError;

        public IndicatorData(Senseable object) {
        }

        public void setWait(LExecutor.WaitI wait) {
            this.wait = wait;
            this.text = null;
            this.curTime = wait.curTime;
        }

        public void setText(String text) {
            this.text = text;
            this.wait = null;
        }

        public void setParseError(boolean parseError) {
            this.parseError = parseError;
        }

        @Override
        public AuxiliaryData reset(Senseable object) {
            // Remove everything on reset
            return null;
        }
    }
}
