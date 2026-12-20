package com.divya.memoria;

import java.util.ArrayList;
import java.util.List;

/**
 * The editor's tool catalogue. One list, four tabs, and a search that reads the same list,
 * so a tool can never be in the search but missing from a tab, or the other way round.
 */
public class EditorTools {

    public static final int TAB_ADJUST = 0, TAB_FILTERS = 1, TAB_ACTIONS = 2, TAB_MARKUP = 3;
    public static final String[] TABS = {"Adjust", "Filters", "Crop", "Markup"};

    public static class Tool {
        public final String key;      // what the editor does with it
        public final int tab;
        public final String name;
        public final String desc;     // one line, plain words, no promises

        Tool(String key, int tab, String name, String desc) {
            this.key = key; this.tab = tab; this.name = name; this.desc = desc;
        }
    }

    public static final Tool[] ALL = {
            new Tool("brightness", TAB_ADJUST, "Brightness", "Lifts or lowers the whole photo"),
            new Tool("contrast", TAB_ADJUST, "Contrast", "Pushes darks and lights apart"),
            new Tool("saturation", TAB_ADJUST, "Saturation", "Colour strength, down to grey"),
            new Tool("warmth", TAB_ADJUST, "Warmth", "Orange on one side, blue on the other"),
            new Tool("tint", TAB_ADJUST, "Tint", "Green on one side, magenta on the other"),
            new Tool("highlights", TAB_ADJUST, "Highlights", "Brightens or recovers the light areas"),
            new Tool("shadows", TAB_ADJUST, "Shadows", "Opens up or deepens the dark areas"),
            new Tool("whites", TAB_ADJUST, "Whites", "Moves the brightest point of the photo"),
            new Tool("blacks", TAB_ADJUST, "Blacks", "Moves the darkest point of the photo"),
            new Tool("tone", TAB_ADJUST, "Tone", "Gentle S-curve for shape and depth"),
            new Tool("bluetone", TAB_ADJUST, "Blue tone", "Cools skies and water without touching skin"),
            new Tool("skintone", TAB_ADJUST, "Skin tone", "Warms faces without shifting the rest"),
            new Tool("pop", TAB_ADJUST, "Pop", "Colour and contrast together, in one slider"),
            new Tool("sharpen", TAB_ADJUST, "Sharpen", "Crisper edges, no change to colour"),
            new Tool("denoise", TAB_ADJUST, "Denoise", "Smooths grain in low light photos"),
            new Tool("vignette", TAB_ADJUST, "Vignette", "Darkens the corners, keeps the centre"),
            new Tool("filter", TAB_FILTERS, "Filters", "Six fixed looks with a live preview of each"),
            new Tool("rotate", TAB_ACTIONS, "Rotate", "Quarter turns left or right"),
            new Tool("flip", TAB_ACTIONS, "Flip", "Mirror across or down"),
            new Tool("straighten", TAB_ACTIONS, "Straighten", "Tilts up to 15 degrees either way"),
            new Tool("perspective", TAB_ACTIONS, "Perspective", "Pulls the corners straight, for buildings and pages"),
            new Tool("crop", TAB_ACTIONS, "Crop", "Freeform, Original, Square or any common shape"),
            new Tool("enhance", TAB_ACTIONS, "Enhance", "One tap light and colour fix, two strengths"),
            new Tool("pen", TAB_MARKUP, "Pen", "Draw a clean line on the photo"),
            new Tool("highlighter", TAB_MARKUP, "Highlighter", "Wide, see-through stroke"),
            new Tool("marker", TAB_MARKUP, "Marker", "Thick solid stroke"),
            new Tool("text", TAB_MARKUP, "Text", "Type, colour, size and angle"),
    };

    public static List<Tool> forTab(int tab) {
        List<Tool> out = new ArrayList<Tool>();
        for (int i = 0; i < ALL.length; i++) if (ALL[i].tab == tab) out.add(ALL[i]);
        return out;
    }

    public static Tool byKey(String key) {
        for (int i = 0; i < ALL.length; i++) if (ALL[i].key.equals(key)) return ALL[i];
        return null;
    }

    public static List<Tool> search(String q) {
        List<Tool> out = new ArrayList<Tool>();
        if (q == null) return out;
        String s = q.trim().toLowerCase();
        if (s.length() == 0) {
            for (int i = 0; i < ALL.length; i++) out.add(ALL[i]);
            return out;
        }
        for (int i = 0; i < ALL.length; i++) {
            Tool t = ALL[i];
            if (t.name.toLowerCase().contains(s) || t.desc.toLowerCase().contains(s)
                    || TABS[t.tab].toLowerCase().contains(s)) out.add(t);
        }
        return out;
    }

    public static int count() { return ALL.length; }
}
