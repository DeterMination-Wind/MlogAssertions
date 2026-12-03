package cardillan.mlogassertions.data;

import arc.Core;
import arc.Events;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import cardillan.mlogassertions.Constants;
import cardillan.mlogassertions.MlogDevTools;
import cardillan.mlogassertions.ui.MapIndicators;
import mindustry.Vars;
import mindustry.core.GameState;
import mindustry.entities.EntityGroup;
import mindustry.game.EventType;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;

public class MapIndex {
    // Keeps a current list of all processors and memory blocks on the map
    public static final Seq<LogicBuild> processors = new Seq<>();
    public static final Seq<MemoryBuild> memories = new Seq<>();

    private static OrderedBuildingGroup orderedBuild;
    private static Building lastBuilding = null;
    private static int lastSize = -1;

    public static void init() {
        final EntityGroup<Building> originalBuild = Groups.build;
        if (Core.settings.getBool(Constants.forceNominalOrder, false)) {
            Groups.build = orderedBuild = new OrderedBuildingGroup();
        }

        Events.on(EventType.StateChangeEvent.class, e -> {
            if (e.to == GameState.State.menu) {
                if (Core.settings.getBool(Constants.forceNominalOrder, false)) {
                    if (orderedBuild == null) orderedBuild = new OrderedBuildingGroup();
                    Groups.build = orderedBuild;
                } else {
                    Groups.build = originalBuild;
                }
                Groups.build.clear();
            }
        });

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
                        if (b instanceof LogicBuild build) {
                            processors.remove(build);
                        } else if (b instanceof MemoryBuild build) {
                            memories.remove(build);
                        }
                    });
                } else if (e.tile.build instanceof LogicBuild build) {
                    processors.remove(build);
                } else if (e.tile.build instanceof MemoryBuild build) {
                    memories.remove(build);
                }
            } else if (e.tile.build instanceof LogicBuild build) {
                processors.add(build);
            } else if (e.tile.build instanceof MemoryBuild build) {
                memories.add(build);
            }
        });

        Events.run(EventType.Trigger.update, () -> {
            if (!Groups.build.isEmpty() && MapIndicators.showUpdateOrder) {
                if (Groups.build == orderedBuild) {
                    if (orderedBuild.processorsUpdated()) updateProcessorIndex();
                } else if (lastSize != Groups.build.size() || lastBuilding != Groups.build.index(lastSize - 1)) {
                    updateProcessorIndex();
                    lastSize = Groups.build.size();
                    lastBuilding = Groups.build.index(lastSize - 1);
                }
            } else {
                lastSize = -1;
            }
        });
    }

    private static void updateProcessorIndex() {
        processors.clear();
        Groups.build.each(b -> {
            if (b instanceof LogicBuild processor) processors.add(processor);
        });
    }
}
