package cardillan.mlogassertions.data;

import arc.Events;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import cardillan.mlogassertions.MlogDevTools;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.gen.Groups;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;

public class MapIndex {
    // Keeps a current list of all processors and memory blocks on the map
    public static final Seq<LogicBuild> processors = new Seq<>();
    public static final Seq<MemoryBuild> memories = new Seq<>();

    private static boolean updateProcessors = false;

    public static void init() {
        Events.on(EventType.ResetEvent.class, e -> {
            processors.clear();
            memories.clear();
        });

        Events.on(EventType.WorldLoadEndEvent.class, e -> {
            updateProcessorIndex();

            memories.clear();
            ObjectSet<MemoryBuild> seen = new ObjectSet<>();
            Vars.world.tiles.eachTile(tile -> {
                if (tile.build instanceof MemoryBuild memory && seen.add(memory)) memories.add(memory);
            });

            MlogDevTools.info("Found " + processors.size + " processors and " + memories.size + " memory blocks on the map.");
        });

        Events.on(EventType.BlockBuildEndEvent.class, e -> {
            if (e.breaking) {
                if (e.tile.build instanceof ConstructBlock.ConstructBuild c && c.prevBuild != null) {
                    c.prevBuild.each(b -> {
                        if (b instanceof LogicBuild) {
                            updateProcessors = true;
                        } else if (b instanceof MemoryBuild build) {
                            memories.remove(build);
                        }
                    });
                    if (updateProcessors) updateProcessorIndex();
                } else if (e.tile.build instanceof LogicBuild) {
                    updateProcessorIndex();
                } else if (e.tile.build instanceof MemoryBuild build) {
                    memories.remove(build);
                }
            } else {
                if (e.tile.build instanceof LogicBuild) {
                    updateProcessorIndex();
                } else if (e.tile.build instanceof MemoryBuild build) {
                    memories.add(build);
                }
            }
        });
    }

    private static void updateProcessorIndex() {
        processors.clear();
        Groups.build.each(b -> {
            if (b instanceof LogicBuild processor) processors.add(processor);
        });
        updateProcessors = false;
    }
}
