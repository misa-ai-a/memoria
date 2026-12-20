package com.divya.memoria;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;

import java.util.ArrayList;
import java.util.List;

/** Plain GridView adapter: every cell is a fixed-size CellView, no nested rows, no weights. */
public class PhotoGridAdapter extends BaseAdapter {

    public interface Listener {
        void onOpen(int index, MediaItem m);
        void onToggle(int index, MediaItem m);
        /** A held finger on a cell: the quick look, not a selection. */
        void onPeek(int index, MediaItem m, View cell);
        boolean isSelection();
        boolean isSelected(MediaItem m);
    }

    private final Context c;
    private final Listener listener;
    private List<MediaItem> items = new ArrayList<MediaItem>();
    private int cellSize = 120;

    public PhotoGridAdapter(Context c, Listener l) {
        this.c = c;
        this.listener = l;
    }

    public void setData(List<MediaItem> data, int cellPx) {
        this.items = data;
        this.cellSize = Math.max(Ui.dp(c, 60), cellPx);
        notifyDataSetChanged();
    }

    public void refresh() { notifyDataSetChanged(); }

    public int getCount() { return items.size(); }
    public Object getItem(int i) { return (i >= 0 && i < items.size()) ? items.get(i) : null; }
    public long getItemId(int i) { return i; }

    public View getView(int position, View convertView, ViewGroup parent) {
        CellView cell;
        if (convertView instanceof CellView) {
            cell = (CellView) convertView;
        } else {
            cell = new CellView(c);
        }
        AbsListView.LayoutParams lp = new AbsListView.LayoutParams(cellSize, cellSize);
        cell.setLayoutParams(lp);
        cell.setMinimumHeight(cellSize);
        cell.setMinimumWidth(cellSize);
        if (position < 0 || position >= items.size()) {
            cell.setLayoutParams(lp);
            return cell;
        }
        MediaItem m = items.get(position);
        cell.bind(m, position, listener.isSelection(), listener.isSelected(m), listener);
        String label = null;
        if (position == 0) label = MediaRepo.badgeLabel(m.dateSec);
        else {
            MediaItem prev = items.get(position - 1);
            if (!MediaRepo.dayKey(m.dateSec).equals(MediaRepo.dayKey(prev.dateSec))) {
                label = MediaRepo.badgeLabel(m.dateSec);
            }
        }
        cell.setDateLabel(label);
        return cell;
    }
}
