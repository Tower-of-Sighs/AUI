package com.sighs.apricityui.layout;

import com.sighs.apricityui.style.*;

import com.sighs.apricityui.init.Element;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

public final class LayoutMeasureCache {
    public static final int SIZE_NATURAL = 1;
    public static final int CONTENT_FLEX = 2;
    public static final int LAYOUT_FLEX = 4;
    public static final int LAYOUT_NORMAL_FLOW = 5;
    public static final int FLEX_ASSIGNED_MAIN_SIZES = 6;
    public static final int SIZE_NATURAL_CONSTRAINED = 7;
    public static final int LAYOUT_GRID = 8;
    public static final int LAYOUT_TABLE = 9;
    private static final int MAX_PARAMETERIZED_ENTRIES = 4096;
    private static final ThreadLocal<State> STATE = new ThreadLocal<>();
    private static final ThreadLocal<Object> CONTEXT = new ThreadLocal<>();
    private static final ThreadLocal<MeasurementProbe> PROBE = new ThreadLocal<>();

    static MeasurementProbe probeMeasurements() {
        return new MeasurementProbe();
    }

    static void recordMeasurement() {
        MeasurementProbe probe = PROBE.get();
        if (probe != null) probe.count++;
    }

    /** Opt-in diagnostics, including measurements outside a layout commit. */
    static final class MeasurementProbe implements AutoCloseable {
        private final MeasurementProbe previous = PROBE.get();
        private int count;

        private MeasurementProbe() { PROBE.set(this); }

        int count() { return count; }

        @Override
        public void close() {
            if (previous == null) PROBE.remove();
            else {
                previous.count += count;
                PROBE.set(previous);
            }
        }
    }

    static Object setContext(Object context) {
        Object previous = CONTEXT.get();
        if (context == null) CONTEXT.remove();
        else CONTEXT.set(context);
        return previous;
    }

    public static void begin() {
        State state = STATE.get();
        if (state == null) {
            state = new State();
            STATE.set(state);
        }
        state.depth++;
    }

    public static void end() {
        State state = STATE.get();
        if (state == null) return;
        state.depth = Math.max(0, state.depth - 1);
    }

    public static boolean isActive() {
        State state = STATE.get();
        return state != null && state.depth > 0;
    }

    public static Size getSize(int mode, Element element, double availableWidth, double availableHeight, boolean natural) {
        if (Size.isMinContentMeasurementContext()) mode += 100;
        State state = STATE.get();
        if (state == null || state.depth <= 0 || element == null) return null;
        if (CONTEXT.get() == null && mode == SIZE_NATURAL && Double.isNaN(availableWidth) && Double.isNaN(availableHeight)) {
            return state.getVersioned(state.naturalSizes, element);
        }
        if (CONTEXT.get() == null && mode == CONTENT_FLEX && Double.isNaN(availableWidth) && Double.isNaN(availableHeight)) {
            return state.getVersioned(natural ? state.naturalFlexContentSizes : state.flexContentSizes, element);
        }
        return state.sizes.get(state.probeKey(mode, element, availableWidth, availableHeight, natural, false));
    }

    public static void putSize(int mode, Element element, double availableWidth, double availableHeight, boolean natural, Size size) {
        if (Size.isMinContentMeasurementContext()) mode += 100;
        State state = STATE.get();
        if (state == null || state.depth <= 0 || element == null || size == null) return;
        if (CONTEXT.get() == null && mode == SIZE_NATURAL && Double.isNaN(availableWidth) && Double.isNaN(availableHeight)) {
            state.putVersioned(state.naturalSizes, element, size);
            return;
        }
        if (CONTEXT.get() == null && mode == CONTENT_FLEX && Double.isNaN(availableWidth) && Double.isNaN(availableHeight)) {
            state.putVersioned(natural ? state.naturalFlexContentSizes : state.flexContentSizes, element, size);
            return;
        }
        state.sizes.put(new Key(mode, element, availableWidth, availableHeight, natural), size);
    }

    public static Object getObject(int mode, Element element, double availableWidth, double availableHeight, boolean natural) {
        if (Size.isMinContentMeasurementContext()) mode += 100;
        State state = STATE.get();
        if (state == null || state.depth <= 0 || element == null) return null;
        return state.objects.get(state.probeKey(mode, element, availableWidth, availableHeight, natural, true));
    }

    public static void putObject(int mode, Element element, double availableWidth, double availableHeight, boolean natural, Object value) {
        if (Size.isMinContentMeasurementContext()) mode += 100;
        State state = STATE.get();
        if (state == null || state.depth <= 0 || element == null || value == null) return;
        state.objects.put(new Key(mode, element, availableWidth, availableHeight, natural, true), value);
    }

    private static final class State {
        private final Map<Element, VersionedSize> naturalSizes = new WeakHashMap<>();
        private final Map<Element, VersionedSize> flexContentSizes = new WeakHashMap<>();
        private final Map<Element, VersionedSize> naturalFlexContentSizes = new WeakHashMap<>();
        private final Map<Key, Size> sizes = new BoundedCache<>(MAX_PARAMETERIZED_ENTRIES);
        private final Map<Key, Object> objects = new BoundedCache<>(MAX_PARAMETERIZED_ENTRIES);
        // 探测用的可变 key：每帧数十万次 get 各 new 一个 Key 是 JFR 里的大头
        // （约 104MB）。命中路径用共享 probe 零分配；put（未命中）才 new 真 key。
        // State 是 ThreadLocal，不存在并发复用。
        private Key probe;
        private int depth = 0;

        private Key probeKey(int mode, Element element, double availableWidth, double availableHeight,
                             boolean natural, boolean includeTextDependency) {
            if (probe == null) {
                probe = new Key(mode, element, availableWidth, availableHeight, natural, includeTextDependency);
            } else {
                probe.set(mode, element, availableWidth, availableHeight, natural, includeTextDependency);
            }
            return probe;
        }

        private Size getVersioned(Map<Element, VersionedSize> entries, Element element) {
            VersionedSize entry = entries.get(element);
            return entry != null && entry.dependency == element.getLayout().layoutDependency()
                    ? entry.value : null;
        }

        private void putVersioned(Map<Element, VersionedSize> entries, Element element, Size value) {
            entries.put(element, new VersionedSize(element.getLayout().layoutDependency(), value));
        }
    }

    private record VersionedSize(long dependency, Size value) {
    }

    private static final class BoundedCache<K, V> extends LinkedHashMap<K, V> {
        private final int capacity;

        private BoundedCache(int capacity) {
            super(256, 0.75f, true);
            this.capacity = capacity;
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
            return size() > capacity;
        }
    }

    private static final class Key {
        private int mode;
        private Object context;
        private Element element;
        private long availableWidth;
        private long availableHeight;
        private boolean natural;
        private long dependency;
        private long textDependency;
        private int hash;

        private Key(int mode, Element element, double availableWidth, double availableHeight, boolean natural) {
            this(mode, element, availableWidth, availableHeight, natural, false);
        }

        private Key(int mode, Element element, double availableWidth, double availableHeight,
                    boolean natural, boolean includeTextDependency) {
            set(mode, element, availableWidth, availableHeight, natural, includeTextDependency);
        }

        private static long bits(double value) {
            return Double.doubleToLongBits(value == 0.0d ? 0.0d : value);
        }

        private void set(int mode, Element element, double availableWidth, double availableHeight,
                         boolean natural, boolean includeTextDependency) {
            this.mode = mode;
            this.context = CONTEXT.get();
            this.element = element;
            this.availableWidth = bits(availableWidth);
            this.availableHeight = bits(availableHeight);
            this.natural = natural;
            this.dependency = element.getLayout().layoutDependency();
            this.textDependency = includeTextDependency ? element.getLayout().textDependency() : 0L;
            int result = 31 * mode + System.identityHashCode(context);
            result = 31 * result + System.identityHashCode(element);
            result = 31 * result + Long.hashCode(this.availableWidth);
            result = 31 * result + Long.hashCode(this.availableHeight);
            result = 31 * result + Boolean.hashCode(natural);
            result = 31 * result + Long.hashCode(this.dependency);
            result = 31 * result + Long.hashCode(this.textDependency);
            this.hash = result;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof Key other)) return false;
            return mode == other.mode
                    && context == other.context
                    && element == other.element
                    && availableWidth == other.availableWidth
                    && availableHeight == other.availableHeight
                    && natural == other.natural
                    && dependency == other.dependency
                    && textDependency == other.textDependency;
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
