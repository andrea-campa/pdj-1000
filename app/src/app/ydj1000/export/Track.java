package app.ydj1000.export;

import java.util.ArrayList;
import java.util.List;

/**
 * One track of the export. Fields read from export.pdb are final; rating, colour,
 * comment and My Tags can be edited on the player and so are not.
 */
public final class Track {
    public final int id;
    public final String title, artist, album, genre, label, key, filePath, analyzePath, artworkPath, dateAdded;
    /** BPM times 100, as rekordbox stores it. */
    public final int tempo;
    public final int durationSec, bitrate, sampleRate, sampleDepth, year;
    /** Raised on the player when "Count plays" is on (kept in {@link app.ydj1000.Edits}). */
    public int playCount;

    public int rating;
    public int color;
    public String comment;
    /** What the export has: an edit that puts these back is not an edit, so it stops counting and is not written. */
    public int exportRating, exportColor;
    public String exportComment;
    public final List<Tag> tags = new ArrayList<Tag>();

    Track(int id, String title, String artist, String album, String genre, String label, String key,
          String filePath, String analyzePath, String artworkPath, String dateAdded, int tempo, int durationSec,
          int bitrate, int sampleRate, int sampleDepth, int year, int playCount, int rating, int color, String comment) {
        this.id = id;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.genre = genre;
        this.label = label;
        this.key = key;
        this.filePath = filePath;
        this.analyzePath = analyzePath;
        this.artworkPath = artworkPath;
        this.dateAdded = dateAdded;
        this.tempo = tempo;
        this.durationSec = durationSec;
        this.bitrate = bitrate;
        this.sampleRate = sampleRate;
        this.sampleDepth = sampleDepth;
        this.year = year;
        this.playCount = playCount;
        this.rating = rating;
        this.color = color;
        this.comment = comment;
        this.exportRating = rating;
        this.exportColor = color;
        this.exportComment = comment == null ? "" : comment;
    }

    public float bpm() { return tempo / 100f; }

    /** "FLAC 16-bit / 44.1 kHz", "MP3 320 kbps". */
    public String format() {
        int dot = filePath.lastIndexOf('.');
        String ext = dot >= 0 ? filePath.substring(dot + 1).toUpperCase(java.util.Locale.ROOT) : "?";
        boolean lossy = ext.equals("MP3") || ext.equals("M4A") || ext.equals("AAC");
        if (lossy && bitrate > 0) return ext + " " + bitrate + " kbps";
        if (sampleRate > 0) {
            String rate = sampleRate % 1000 == 0 ? String.valueOf(sampleRate / 1000) : String.format(java.util.Locale.ROOT, "%.1f", sampleRate / 1000f);
            return ext + (sampleDepth > 0 ? " " + sampleDepth + "-bit /" : "") + " " + rate + " kHz";
        }
        return ext;
    }

    public boolean hasTag(Tag t) { return tags.contains(t); }

    @Override public String toString() { return artist + " - " + title; }
}
