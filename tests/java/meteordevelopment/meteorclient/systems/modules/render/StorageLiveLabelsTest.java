package meteordevelopment.meteorclient.systems.modules.render;

import java.util.List;

public final class StorageLiveLabelsTest {
    public static void main(String[] args) {
        StorageLiveLabels labels = new StorageLiveLabels();
        labels.offer("Far chest", 9, 0, 0, 81, 1, 3);
        labels.offer("Furnace", 3, 0, 0, 9, 2, 3);
        labels.offer("Barrel", 2, 0, 0, 4, 3, 3);
        labels.offer("Nearby chest", 1, 0, 0, 1, 4, 3);
        List<StorageLiveLabels.Entry> nearest = labels.nearestFirst();
        check(nearest.size() == 3, "label count is bounded");
        check(nearest.get(0).name().equals("Nearby chest") && nearest.get(1).name().equals("Barrel")
            && nearest.get(2).name().equals("Furnace"), "nearest candidates replace farther ones");
        check(StorageLiveLabels.text(nearest.get(0)).equals("Nearby chest · 1 block"), "singular distance");
        check(StorageLiveLabels.text(nearest.get(1)).equals("Barrel · 2 blocks"), "plural distance");
        labels.offer("Invalid", 0, 0, 0, Double.NaN, 0, 3);
        labels.offer("Invalid", Double.POSITIVE_INFINITY, 0, 0, 0, 0, 3);
        labels.offer(" ", 0, 0, 0, 0, 0, 3);
        check(labels.nearestFirst().equals(nearest), "invalid labels are ignored");
        labels.clear();
        labels.offer("Second", 2, 0, 0, 4, 1, 1);
        labels.offer("First", -2, 0, 0, 4, 1, 1);
        check(labels.nearestFirst().getFirst().name().equals("First"), "equal distances use stable position ordering");
        labels.clear();
        check(labels.nearestFirst().isEmpty(), "labels do not persist across frames");
        int[] calls = {0};
        labels.offer("Shelf", () -> { calls[0]++; return "Received: Diamond ×2"; }, 0, 0, 0, 4, 1, 1);
        labels.offer("Far", () -> { calls[0]++; return "unused"; }, 5, 0, 0, 25, 1, 1);
        check(calls[0] == 1, "only selected candidates read item details");
        check(StorageLiveLabels.text(labels.nearestFirst().getFirst()).equals("Shelf · 2 blocks · Received: Diamond ×2"),
            "distance remains visible before item details");
        check(StorageLiveLabels.compactText(labels.nearestFirst().getFirst()).equals("Shelf · 2 blocks"),
            "compact fallback preserves storage type and distance");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
