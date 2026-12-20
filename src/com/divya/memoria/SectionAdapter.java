package com.divya.memoria;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Day sections with a full-width header, then rows of fixed-size cells. */
public class SectionAdapter extends BaseAdapter implements android.widget.SectionIndexer {

    private final Context c;
    private final PhotoGridAdapter.Listener listener;
    private final List<Object> rows = new ArrayList<Object>();
    private final List<Integer> starts = new ArrayList<Integer>();
    private final List<Boolean> groupFirst = new ArrayList<Boolean>();
    private int cellSize = 120;
    private int cols = 3;
    private int gap;

    public SectionAdapter(Context c, PhotoGridAdapter.Listener l) {
        this.c = c;
        this.listener = l;
        this.gap = Ui.dp(c, 2);
    }

    public void setData(List<MediaItem> items, int cols, int cellSize) {
        this.cols = Math.max(3, cols);
        this.cellSize = Math.max(Ui.dp(c, 60), cellSize);
        rows.clear();
        starts.clear();
        groupFirst.clear();
        int i = 0;
        int n = items.size();
        while (i < n) {
            String key = MediaRepo.dayKey(items.get(i).dateSec);
            rows.add(MediaRepo.dayLabel(items.get(i).dateSec));
            starts.add(-1);
            groupFirst.add(Boolean.FALSE);
            boolean firstRowOfGroup = true;
            while (i < n && MediaRepo.dayKey(items.get(i).dateSec).equals(key)) {
                int end = Math.min(n, i + this.cols);
                rows.add(new ArrayList<MediaItem>(items.subList(i, end)));
                starts.add(i);
                groupFirst.add(Boolean.valueOf(firstRowOfGroup));
                firstRowOfGroup = false;
                i = end;
            }
        }
        notifyDataSetChanged();
    }

    public void refresh() { notifyDataSetChanged(); }

    /** Section indexer so the scrollbar can jump between days. */
    public Object[] getSections() {
        List<String> sections = new ArrayList<String>();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) instanceof String) sections.add((String) rows.get(i));
        }
        return sections.toArray();
    }

    public int getPositionForSection(int sectionIndex) {
        int seen = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) instanceof String) {
                seen++;
                if (seen == sectionIndex) return i;
            }
        }
        return 0;
    }

    public int getSectionForPosition(int position) {
        int seen = 0;
        for (int i = 0; i <= position && i < rows.size(); i++) {
            if (rows.get(i) instanceof String) seen++;
        }
        return Math.max(0, seen - 1);
    }

    public int getCount() { return rows.size(); }

    /**
     * A position can be asked for while the list is being rebuilt, and an empty list is a normal
     * state during the first scan rather than an error. Every positional accessor answers safely.
     */
    public Object getItem(int i) { return (i >= 0 && i < rows.size()) ? rows.get(i) : null; }
    public long getItemId(int i) { return i; }

    public int getViewTypeCount() { return 2; }
    public int getItemViewType(int position) {
        return (position >= 0 && position < rows.size() && rows.get(position) instanceof String) ? 0 : 1;
    }
    public boolean isEnabled(int position) {
        return position >= 0 && position < rows.size() && !(rows.get(position) instanceof String);
    }

    /** The day label of the section this row sits in, for the floating date chip. */
    public String sectionTitleAt(int row) {
        int r = Math.min(Math.max(0, row), rows.size() - 1);
        for (; r >= 0; r--) {
            Object o = rows.get(r);
            if (o instanceof String) return (String) o;
        }
        return "";
    }

    /** Row that holds this media index, or the closest one before it. */
    public int rowForMedia(int mediaIndex) {
        int best = 0;
        for (int r = 0; r < starts.size(); r++) {
            int s = starts.get(r);
            if (s >= 0 && s <= mediaIndex) best = r;
        }
        return best;
    }

    public int mediaAt(int row) {
        for (int r = Math.max(0, row); r < starts.size(); r++) {
            int s = starts.get(r);
            if (s >= 0) return s;
        }
        return 0;
    }

    public View getView(int position, View convertView, ViewGroup parent) {
        if (position < 0 || position >= rows.size()) {
            // a row that is no longer there: an empty cell of the right size keeps the layout sane
            View blank = new View(c);
            blank.setLayoutParams(new AbsListView.LayoutParams(cellSize, cellSize));
            return blank;
        }
        Object row = rows.get(position);
        if (row instanceof String) {
            TextView header = new TextView(c);
            header.setText((String) row);
            header.setTextSize(12);
            header.setTypeface(null, android.graphics.Typeface.BOLD);
            header.setTextColor(Ui.TEXT);
            header.setPadding(Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 8));
            header.setLayoutParams(new AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return header;
        }

        @SuppressWarnings("unchecked")
        List<MediaItem> cells = (List<MediaItem>) row;
        int startIndex = starts.get(position);
        LinearLayout line;
        if (convertView instanceof LinearLayout
                && ((LinearLayout) convertView).getChildCount() == cells.size() + 1) {
            line = (LinearLayout) convertView;
        } else {
            line = new LinearLayout(c);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setLayoutParams(new AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, cellSize));
            for (int i = 0; i < cells.size(); i++) {
                CellView cell = new CellView(c);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cellSize, cellSize);
                if (i > 0) lp.setMargins(gap, 0, 0, 0);
                cell.setLayoutParams(lp);
                line.addView(cell);
            }
            View filler = new View(c);
            filler.setLayoutParams(new LinearLayout.LayoutParams(0, 1, Math.max(0, cols - cells.size())));
            line.addView(filler);
        }
        for (int i = 0; i < cells.size(); i++) {
            MediaItem m = cells.get(i);
            CellView cell = (CellView) line.getChildAt(i);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) cell.getLayoutParams();
            if (lp.width != cellSize) {
                lp.width = cellSize;
                lp.height = cellSize;
                cell.setLayoutParams(lp);
            }
            cell.bind(m, startIndex + i, listener.isSelection(), listener.isSelected(m), listener);
            cell.setDateLabel(null);
        }
        return line;
    }
}
