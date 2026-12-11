package app.ydj1000.export;

import java.util.Comparator;

/**
 * The sort orders a rekordbox export can switch on (device settings, Sort tab).
 * {@link #menuItem} is the browse column number rekordbox stores in export.pdb's
 * sort table (type 18) and names in its column table (type 16).
 */
public enum SortKey {
    DEFAULT(25, "Default"),
    TITLE(26, "Title"),
    ARTIST(2, "Artist"),
    ALBUM(3, "Album"),
    GENRE(1, "Genre"),
    BPM(5, "BPM"),
    KEY(11, "Key"),
    RATING(6, "Rating"),
    COLOUR(13, "Colour"),
    LENGTH(14, "Length"),
    BITRATE(15, "Bitrate"),
    YEAR(7, "Year"),
    LABEL(9, "Label"),
    COMMENT(21, "Comment"),
    DATE_ADDED(22, "Date added"),
    PLAY_COUNT(23, "Play count"),
    FILE_NAME(16, "File name");

    public final int menuItem;
    public final String label;

    SortKey(int menuItem, String label) {
        this.menuItem = menuItem;
        this.label = label;
    }

    static SortKey forMenuItem(int item) {
        if (item == 4) return TITLE; // the "TRACK" column sorts by title too
        for (SortKey k : values()) if (k.menuItem == item) return k;
        return null;
    }

    /** The comparator for this order; null for DEFAULT, which keeps the list's own order. */
    public Comparator<Track> comparator() {
        switch (this) {
            case DEFAULT: return null;
            case TITLE: return byText(0);
            case ARTIST: return byText(1);
            case ALBUM: return byText(2);
            case GENRE: return byText(3);
            case LABEL: return byText(4);
            case COMMENT: return byText(5);
            case FILE_NAME: return byText(6);
            case BPM: return byNumber(0, false);
            case KEY: return byNumber(1, false);
            case RATING: return byNumber(2, true);
            case COLOUR: return byNumber(3, false);
            case LENGTH: return byNumber(4, false);
            case BITRATE: return byNumber(5, true);
            case YEAR: return byNumber(6, true);
            case PLAY_COUNT: return byNumber(7, true);
            case DATE_ADDED: return new Comparator<Track>() {
                @Override public int compare(Track a, Track b) {
                    int c = b.dateAdded.compareTo(a.dateAdded); // newest first
                    return c != 0 ? c : a.title.compareToIgnoreCase(b.title);
                }
            };
            default: return null;
        }
    }

    private static String text(Track t, int field) {
        switch (field) {
            case 0: return t.title;
            case 1: return t.artist;
            case 2: return t.album;
            case 3: return t.genre;
            case 4: return t.label;
            case 5: return t.comment;
            default: return t.filePath.substring(t.filePath.lastIndexOf('/') + 1);
        }
    }

    private static long number(Track t, int field) {
        switch (field) {
            case 0: return t.tempo;
            case 1: return Keys.code(t.key) == 0 ? Long.MAX_VALUE : Keys.code(t.key);
            case 2: return t.rating;
            case 3: return t.color == 0 ? Long.MAX_VALUE : t.color;
            case 4: return t.durationSec;
            case 5: return t.bitrate;
            case 6: return t.year;
            default: return t.playCount;
        }
    }

    /** Empty values sort last; ties fall back to title. */
    private static Comparator<Track> byText(final int field) {
        return new Comparator<Track>() {
            @Override public int compare(Track a, Track b) {
                String x = text(a, field), y = text(b, field);
                if (x.isEmpty() != y.isEmpty()) return x.isEmpty() ? 1 : -1;
                int c = x.compareToIgnoreCase(y);
                return c != 0 || field == 0 ? c : a.title.compareToIgnoreCase(b.title);
            }
        };
    }

    private static Comparator<Track> byNumber(final int field, final boolean descending) {
        return new Comparator<Track>() {
            @Override public int compare(Track a, Track b) {
                long x = number(a, field), y = number(b, field);
                int c = x == y ? 0 : (x < y ? -1 : 1);
                if (descending) c = -c;
                return c != 0 ? c : a.title.compareToIgnoreCase(b.title);
            }
        };
    }
}
