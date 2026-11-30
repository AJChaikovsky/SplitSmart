package com.splitsmart.app.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.splitsmart.app.R;
import com.splitsmart.app.model.IncomingReminder;
import com.splitsmart.app.model.Reminder;

import java.util.ArrayList;
import java.util.List;

/** Received reminders; unread ones are bold with a highlighted badge. */
class ReminderAdapter extends RecyclerView.Adapter<ReminderAdapter.VH> {
    private final UiUtils.Callback<IncomingReminder> onToggleRead;
    private final List<IncomingReminder> items = new ArrayList<>();

    ReminderAdapter(UiUtils.Callback<IncomingReminder> onToggleRead) {
        this.onToggleRead = onToggleRead;
    }

    void submit(List<IncomingReminder> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_reminder, parent, false));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        IncomingReminder item = items.get(position);
        Reminder reminder = item.getReminder();
        Context ctx = holder.itemView.getContext();
        boolean read = reminder.isRead();
        holder.status.setText(read ? R.string.reminder_read : R.string.reminder_unread);
        holder.status.setTextColor(ContextCompat.getColor(ctx, read ? R.color.text_secondary : R.color.primary));
        holder.headline.setText(ctx.getString(R.string.reminder_headline,
                item.getFromName(), UiUtils.formatMoney(reminder.getAmount())));
        holder.headline.setTypeface(null, read ? Typeface.NORMAL : Typeface.BOLD);
        holder.group.setText(reminder.getGroupName());
        holder.date.setText(DateUtils.formatDateTime(ctx, reminder.getCreatedAt(),
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_SHOW_TIME
                        | DateUtils.FORMAT_ABBREV_MONTH));
        holder.toggle.setText(read ? R.string.mark_unread : R.string.mark_read);
        holder.toggle.setOnClickListener(v -> onToggleRead.accept(item));
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView status;
        final TextView headline;
        final TextView group;
        final TextView date;
        final MaterialButton toggle;

        VH(View view) {
            super(view);
            status = view.findViewById(R.id.tvStatus);
            headline = view.findViewById(R.id.tvHeadline);
            group = view.findViewById(R.id.tvGroup);
            date = view.findViewById(R.id.tvDate);
            toggle = view.findViewById(R.id.btnToggleRead);
        }
    }
}
