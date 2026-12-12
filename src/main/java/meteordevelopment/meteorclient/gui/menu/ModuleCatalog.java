/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.menu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Search and pagination independent of the client and its widgets. */
public final class ModuleCatalog {
    private static final Comparator<Document> ALPHABETICAL = Comparator.comparing((Document doc) -> doc.title)
        .thenComparing(doc -> doc.key);
    private final List<Document> documents;

    public ModuleCatalog(List<Document> documents) {
        this.documents = List.copyOf(documents);
    }

    public List<Hit> search(String query, String category, Status status, Order order) {
        String normalized = normalize(query);
        String[] words = normalized.isEmpty() ? new String[0] : normalized.split(" ");
        List<Hit> matches = new ArrayList<>();
        for (Document doc : documents) {
            if ((category != null && !doc.category.equals(category)) || !status.matches(doc)) continue;

            int score = score(doc, normalized, words);
            if (score >= 0) matches.add(new Hit(doc, score));
        }
        Comparator<Hit> byName = Comparator.comparing(Hit::document, ALPHABETICAL);
        Comparator<Hit> comparator = switch (order) {
            case Relevance -> Comparator.comparingInt(Hit::score).reversed().thenComparing(byName);
            case Name -> byName;
            case Category -> Comparator.comparing((Hit hit) -> hit.document.category).thenComparing(byName);
        };
        matches.sort(comparator);
        return matches;
    }

    private static int score(Document doc, String query, String[] words) {
        if (words.length == 0) return 0;
        int score = doc.title.equals(query) || doc.id.equals(query) ? 160 : doc.title.startsWith(query) ? 80 : 0;
        for (String word : words) {
            if (doc.title.contains(word) || doc.id.contains(word)) score += 20;
            else if (doc.aliases.contains(word)) score += 12;
            else if (doc.settings.contains(word)) score += 8;
            else if (doc.description.contains(word)) score += 4;
            else if (doc.categoryText.contains(word)) score += 2;
            else return -1;
        }
        return score;
    }

    public static <T> Page<T> page(List<T> entries, int requestedIndex, int pageSize) {
        if (pageSize <= 0) throw new IllegalArgumentException("Page size must be positive.");
        int total = entries.size();
        int pages = total == 0 ? 1 : 1 + (total - 1) / pageSize;
        int page = Math.clamp(requestedIndex, 0, pages - 1);
        int first = page * pageSize;
        int stop = first + Math.min(pageSize, total - first);
        return new Page<>(List.copyOf(entries.subList(first, stop)), page, pages, first, total);
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replace('-', ' ').replace('_', ' ').strip().replaceAll("\\s+", " ");
    }

    public enum Status {
        All,
        Enabled,
        Disabled,
        Favorites;

        boolean matches(Document doc) {
            return switch (this) {
                case All -> true;
                case Enabled -> doc.enabled;
                case Disabled -> !doc.enabled;
                case Favorites -> doc.favorite;
            };
        }
    }

    public enum Order {
        Relevance, Name, Category
    }

    public static final class Document {
        public final String key;
        private final String category;
        private final String categoryText;
        private final String id;
        private final String title;
        private final String aliases;
        private final String settings;
        private final String description;
        private boolean enabled;
        private boolean favorite;

        public Document(String key, String category, String title, String aliases, String settings, String description) {
            this.key = key;
            this.category = category;
            categoryText = normalize(category);
            id = normalize(key);
            this.title = normalize(title);
            this.aliases = normalize(aliases);
            this.settings = normalize(settings);
            this.description = normalize(description);
        }

        public boolean updateState(boolean enabled, boolean favorite) {
            boolean changed = this.enabled != enabled || this.favorite != favorite;
            this.enabled = enabled;
            this.favorite = favorite;
            return changed;
        }
    }

    public record Hit(Document document, int score) {}

    public record Page<T>(List<T> entries, int index, int pages, int first, int total) {}
}
