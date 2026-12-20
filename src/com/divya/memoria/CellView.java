package com.divya.memoria;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

public class CellView extends FrameLayout {

    private final ImageView thumb;
    private final TextView dur;
    private final ImageView heart;
    private final View dim;
    private final ImageView check;
    private final TextView dateChip;
    private MediaItem item;
    private int index;

    public CellView(Context c) {
        super(c);
        setPadding(Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2));
        setMinimumHeight(Ui.dp(c, 100));
        setMinimumWidth(Ui.dp(c, 100));

        thumb = new ImageView(c);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.SURFACE2);
        bg.setCornerRadius(Ui.dp(c, 10));
        thumb.setBackground(bg);
        thumb.setImageResource(R.drawable.ic_photos);
        thumb.setColorFilter(0x33FFFFFF);
        addView(thumb);

        dur = Ui.text(c, "", 11, 0xFFFFFFFF, true);
        dur.setPadding(Ui.dp(c, 5), Ui.dp(c, 2), Ui.dp(c, 5), Ui.dp(c, 2));
        dur.setBackground(Ui.round(0x99000000, 8, c));
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.gravity = Gravity.BOTTOM | Gravity.END;
        dlp.setMargins(0, 0, Ui.dp(c, 4), Ui.dp(c, 4));
        addView(dur, dlp);

        heart = Ui.icon(c, R.drawable.ic_fav, 0xFFFF4D8D, 11);
        heart.setPadding(Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3), Ui.dp(c, 3));
        heart.setBackground(Ui.circle(0x99000000));   // the same scrim as the duration chip, so it reads over a pale photo
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(Ui.dp(c, 20), Ui.dp(c, 20));
        hlp.gravity = Gravity.TOP | Gravity.START;
        hlp.setMargins(Ui.dp(c, 6), Ui.dp(c, 6), 0, 0);
        addView(heart, hlp);

        dim = new View(c);
        addView(dim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        check = Ui.icon(c, R.drawable.ic_check, 0xFFFFFFFF, 13);
        check.setPadding(Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2));
        GradientDrawable cb = new GradientDrawable();
        cb.setShape(GradientDrawable.OVAL);
        cb.setStroke(Ui.dp(c, 1.5f), 0xFFFFFFFF);
        check.setBackground(cb);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22));
        clp.gravity = Gravity.TOP | Gravity.END;
        clp.setMargins(0, Ui.dp(c, 5), Ui.dp(c, 5), 0);
        addView(check, clp);

        dateChip = Ui.text(c, "", 9.5f, 0xFFFFFFFF, true);
        dateChip.setSingleLine(true);
        dateChip.setPadding(Ui.dp(c, 6), Ui.dp(c, 3), Ui.dp(c, 6), Ui.dp(c, 3));
        dateChip.setBackground(Ui.round(0x99000000, 8, c));
        dateChip.setVisibility(GONE);
        FrameLayout.LayoutParams dlp2 = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp2.gravity = Gravity.BOTTOM | Gravity.START;
        dlp2.setMargins(Ui.dp(c, 5), 0, 0, Ui.dp(c, 5));
        addView(dateChip, dlp2);
    }

    public void setDateLabel(String label) {
        if (label == null || label.length() == 0) {
            dateChip.setVisibility(GONE);
        } else {
            dateChip.setText(label);
            int cell = getLayoutParams() != null ? getLayoutParams().width : getWidth();
            if (cell <= 0) cell = getWidth();
            int avail = cell - Ui.dp(getContext(), 10) - Ui.dp(getContext(), 12);
            dateChip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9.5f);
            if (avail > 0 && dateChip.getPaint().measureText(label) > avail) {
                dateChip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 8f);
            }
            if (avail > 0 && dateChip.getPaint().measureText(label) > avail) {
                dateChip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 7f);
            }
            dateChip.setVisibility(VISIBLE);
        }
    }

    public String debug() {
        return thumb.getWidth() + "\u00D7" + thumb.getHeight()
                + (thumb.getDrawable() != null ? " img" : " noimg")
                + " cell " + getWidth() + "\u00D7" + getHeight();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int size = getLayoutParams() != null ? getLayoutParams().width : Ui.dp(getContext(), 110);
        if (size <= 0) size = Ui.dp(getContext(), 110);
        int spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
        super.onMeasure(spec, spec);
    }

    public void bind(final MediaItem m, final int idx, boolean selectionMode, boolean selected, final PhotoGridAdapter.Listener listener) {
        item = m;
        index = idx;
        thumb.setImageResource(R.drawable.ic_photos);
        thumb.setColorFilter(Ui.dark ? 0x66FFFFFF : 0x66000000);
        // a row the app could not check is shown, and shown differently, never hidden
        thumb.setBackgroundColor(m.unconfirmed ? 0x33FF4D6D : (Ui.dark ? 0xFF23222E : 0xFFE7E4F2));
        Thumbs.load(getContext(), m, thumb);
        dur.setVisibility(m.video ? VISIBLE : GONE);
        if (m.video) dur.setText(Ui.duration(m.durationMs));
        heart.setVisibility(MediaRepo.FAVS.contains(m.key()) ? VISIBLE : GONE);
        dim.setVisibility(selectionMode ? VISIBLE : GONE);
        dim.setBackgroundColor(selected ? 0x55201A4A : 0x22000000);
        check.setVisibility(selectionMode ? VISIBLE : GONE);
        if (selected) {
            GradientDrawable cb = new GradientDrawable();
            cb.setShape(GradientDrawable.OVAL);
            cb.setColor(Ui.ACCENT);
            cb.setStroke(Ui.dp(getContext(), 1.5f), 0xFFFFFFFF);
            check.setBackground(cb);
            check.setImageResource(R.drawable.ic_check);
            check.setColorFilter(0xFFFFFFFF);
        } else {
            // nothing chosen yet: an empty ring, never a tick
            GradientDrawable cb = new GradientDrawable();
            cb.setShape(GradientDrawable.OVAL);
            cb.setColor(0x66000000);
            cb.setStroke(Ui.dp(getContext(), 1.5f), 0xFFFFFFFF);
            check.setBackground(cb);
            check.setImageDrawable(null);
        }
        setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                if (listener.isSelection()) listener.onToggle(index, item);
                else listener.onOpen(index, item);
            }
        });
        setOnLongClickListener(new OnLongClickListener() {
            public boolean onLongClick(View v) {
                // holding a photo starts choosing, with this photo chosen; holding one that is
                // already chosen keeps it chosen rather than undoing it under the finger
                if (!listener.isSelected(item)) listener.onToggle(index, item);
                return true;
            }
        });
    }
}
