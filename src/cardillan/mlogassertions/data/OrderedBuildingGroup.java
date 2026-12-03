package cardillan.mlogassertions.data;

import arc.Core;
import arc.func.Boolf;
import arc.func.Cons;
import arc.math.geom.QuadTree;
import arc.math.geom.Rect;
import arc.struct.IntSet;
import arc.struct.Seq;
import arc.util.Nullable;
import arc.util.Time;
import arc.util.pooling.Pools;
import mindustry.entities.EntityGroup;
import mindustry.gen.Building;
import mindustry.gen.Drawc;
import mindustry.gen.Entityc;

import java.util.Comparator;
import java.util.Iterator;

public class OrderedBuildingGroup extends EntityGroup<Building> {
    private static int lastId = 0;

    private final Seq<Building> array;
    private final Rect viewport = new Rect();
    private boolean clearing;

    private int index;

    private Seq<Time.DelayRun> timeRuns = new Seq<>();

    public static int nextId() {
        if (lastId >= Integer.MAX_VALUE - 2) lastId = 0;
        return lastId++;
    }

    /**
     * Makes sure the next ID counter is higher than this number, so future entities cannot possibly use this ID.
     */
    public static void checkNextId(int id) {
        lastId = Math.max(lastId, id + 1);
    }

    public OrderedBuildingGroup() {
        super(Building.class, false, false);
        array = new Seq<>(true, 32, Building.class);
    }

    /**
     * @return entities with colliding IDs, or an empty array.
     */
    public Seq<Building> checkIDCollisions() {
        Seq<Building> out = new Seq<>();
        IntSet ints = new IntSet();
        each(u -> {
            if (!ints.add(u.id())) {
                out.add(u);
            }
        });
        return out;
    }

    public void sort(Comparator<? super Building> comp) {
        array.sort(comp);
    }

    public void collide() {
        throw new RuntimeException("Unsupported for building!");
    }

    public void updatePhysics() {
        throw new RuntimeException("Unsupported for building!");
    }

    public void update() {
        for (index = 0; index < array.size; index++) {
            array.items[index].update();
        }
    }

    public void update(Boolf<Building> filter) {
        for (index = 0; index < array.size; index++) {
            var item = array.items[index];
            if (filter.get(item)) array.items[index].update();
        }
    }

    public Seq<Building> copy() {
        return copy(new Seq<>());
    }

    public Seq<Building> copy(Seq<Building> arr) {
        arr.addAll(array);
        return arr;
    }

    public void each(Cons<Building> cons) {
        for (index = 0; index < array.size; index++) {
            cons.get(array.items[index]);
        }
    }

    public void each(Boolf<Building> filter, Cons<Building> cons) {
        for (index = 0; index < array.size; index++) {
            if (filter.get(array.items[index])) cons.get(array.items[index]);
        }
    }

    public void draw(Cons<Building> cons) {
        Core.camera.bounds(viewport);

        for (index = 0; index < array.size; index++) {
            Drawc draw = (Drawc) array.items[index];
            float clip = draw.clipSize();
            if (viewport.overlaps(draw.x() - clip / 2f, draw.y() - clip / 2f, clip, clip)) {
                cons.get((Building) draw);
            }
        }
    }

    public boolean useTree() {
        return false;
    }

    public boolean mappingEnabled() {
        return false;
    }

    @Nullable
    public Building getByID(int id) {
        throw new RuntimeException("Mapping is not enabled for group " + id + "!");
    }

    public void removeByID(int id) {
        throw new RuntimeException("Mapping is not enabled for group " + id + "!");
    }

    public void intersect(float x, float y, float width, float height, Cons<? super Building> out) {
        throw new RuntimeException("Spatial is not supported!");
    }

    public boolean intersect(float x, float y, float width, float height, Boolf<? super Building> out) {
        throw new RuntimeException("Spatial is not supported!");
    }

    public Seq<Building> intersect(float x, float y, float width, float height) {
        throw new RuntimeException("Spatial is not supported!");
    }

    public QuadTree tree() {
        throw new RuntimeException("Spatial is not supported!");
    }

    public Seq<Building> rawSeq() {
        return array;
    }

    /**
     * Resizes the internal quadtree, if it is enabled.
     */
    public void resize(float x, float y, float w, float h) {
    }

    public boolean isEmpty() {
        return array.size == 0;
    }

    public Building index(int i) {
        return array.get(i);
    }

    public int size() {
        return array.size;
    }

    public boolean contains(Boolf<Building> pred) {
        return array.contains(pred);
    }

    public int count(Boolf<Building> pred) {
        return array.count(pred);
    }

    public int binarySearch(Building key) {
        int low = 0;
        int high = array.size - 1;

        while (low <= high) {
            int mid = (low + high) >>> 1;
            Building midVal = array.items[mid];

            if (midVal.tile.y > key.tile.y || midVal.tile.y == key.tile.y && midVal.tile.x > key.tile.x) {
                // Too high
                high = mid - 1;
            } else if (midVal.tile.y < key.tile.y || midVal.tile.y == key.tile.y && midVal.tile.x < key.tile.x) {
                // Too low
                low = mid + 1;
            } else {
                return mid;
            }
        }

        return low;
    }

    public void add(Building type) {
        addIndex(type);
    }

    public int addIndex(Building b) {
        if (b == null) throw new RuntimeException("Cannot add a null entity!");

        if (array.size == 0) {
            array.add(b);
            return 0;
        }

        // Optimize initial load
        Building last = array.items[array.size - 1];
        if (last.tile.y < b.tile.y || last.tile.y == b.tile.y && last.tile.x < b.tile.x) {
            array.add(b);
            return array.size - 1;
        }

        int idx = binarySearch(b);
        array.insert(idx, b);

        for (int i = idx + 1; i < array.size; i++) {
            array.items[i].setIndex__build(i);
        }

        if (index >= idx) {
            index++;
        }

        return idx;
    }

    public void remove(Building type) {
        if (clearing) return;
        if (type == null) throw new RuntimeException("Cannot remove a null entity!");
        int idx = array.indexOf(type, true);
        if (idx != -1) {
            array.remove(idx);

            for (int i = idx; i < array.size; i++) {
                array.items[i].setIndex__build(i);
            }

            //fix iteration index when removing
            if (index >= idx) {
                index--;
            }
        }
    }

    public void removeIndex(Building type, int idx) {
        if (clearing) return;
        if (type == null) throw new RuntimeException("Cannot remove a null entity!");
        if (idx != -1 && idx < array.size) {
            array.remove(idx);

            for (int i = idx; i < array.size; i++) {
                array.items[i].setIndex__build(i);
            }

            //fix iteration index when removing
            if (index >= idx) {
                index--;
            }
        }
    }

    public void clear() {
        clearing = true;

        array.each(Entityc::remove);
        array.clear();
        Pools.freeAll(timeRuns, true);
        timeRuns.clear();

        clearing = false;
    }

    @Nullable
    public Building find(Boolf<Building> pred) {
        return array.find(pred);
    }

    @Nullable
    public Building first() {
        return array.first();
    }

    @Override
    public Iterator<Building> iterator() {
        return array.iterator();
    }

    @Override
    public String toString() {
        return array.toString();
    }
}
