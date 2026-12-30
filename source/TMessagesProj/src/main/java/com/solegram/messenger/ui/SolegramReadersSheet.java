package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.solegram.messenger.SolegramReadAvatars;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.ProfileActivity;

/** Everyone who read my message in a group (from SolegramReadAvatars), with the time; a tap opens the profile. */
public class SolegramReadersSheet extends BottomSheet {

    public static void show(BaseFragment fragment, MessageObject message) {
        if (fragment == null || message == null || fragment.getParentActivity() == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final SolegramReadAvatars.Entry entry = SolegramReadAvatars.peek(account, message);
        if (entry == null || entry.count() == 0) {
            return;
        }
        new SolegramReadersSheet(fragment, account, entry).show();
    }

    private final long[] ids;
    private final int[] dates;
    private boolean entered;

    private SolegramReadersSheet(BaseFragment fragment, int account, SolegramReadAvatars.Entry entry) {
        super(fragment.getParentActivity(), false, fragment.getResourceProvider());
        ids = entry.ids.clone();
        dates = entry.dates.clone();
        final Context context = getContext();
        fixNavigationBar(getThemedColor(Theme.key_dialogBackground));

        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);

        final TextView title = new TextView(context);
        title.setText(getString(R.string.SG_ReadersTitle));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22, 18, 22, 0));

        final TextView sub = new TextView(context);
        sub.setText(LocaleController.formatPluralString("SG_ReadersCount", ids.length));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        sub.setTextColor(getThemedColor(Theme.key_dialogTextGray2));
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(sub, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22, 4, 22, 10));

        final MessagesController mc = MessagesController.getInstance(account);
        final RecyclerListView list = new RecyclerListView(context, resourcesProvider);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setVerticalScrollBarEnabled(false);
        list.setAdapter(new RecyclerListView.SelectionAdapter() {
            @Override
            public boolean isEnabled(RecyclerView.ViewHolder holder) {
                return true;
            }

            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
                final UserCell cell = new UserCell(context, 6, 0, false, false, resourcesProvider);
                cell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new RecyclerListView.Holder(cell);
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                final UserCell cell = (UserCell) holder.itemView;
                final TLRPC.User user = mc.getUser(ids[position]);
                final CharSequence status = dates[position] > 0
                    ? LocaleController.formatString(R.string.SG_ReadAt, LocaleController.formatSeenDate(dates[position]))
                    : getString(R.string.SG_ReadNoTime);
                cell.setData(user, null, status, 0, position != ids.length - 1);
                // the rows come in one after another the first time the list is shown
                if (!entered && position < 14) {
                    cell.setAlpha(0f);
                    cell.setTranslationY(dp(14));
                    cell.animate().alpha(1f).translationY(0).setStartDelay(60L + 38L * position).setDuration(300)
                        .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
                } else {
                    cell.animate().cancel();
                    cell.setAlpha(1f);
                    cell.setTranslationY(0);
                }
            }

            @Override
            public int getItemCount() {
                return ids.length;
            }
        });
        list.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= ids.length) {
                return;
            }
            dismiss();
            final Bundle args = new Bundle();
            args.putLong("user_id", ids[position]);
            fragment.presentFragment(new ProfileActivity(args));
        });
        list.postDelayed(() -> entered = true, 900);
        final int rows = Math.min(ids.length, 7);
        root.addView(list, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, Math.max(1, rows) * 58 + 8));
        setCustomView(root);
    }
}
