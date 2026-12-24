/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import android.content.Context;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.view.View;

import com.solegram.messenger.FeedController;
import com.solegram.messenger.SolegramConfig;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/**
 * The Feed's settings (the Feed's ⋮ menu): how much of each kind of content the Feed shows. A live picture of the mix
 * at the top, three ready styles, then the similar channels' amounts, the own channels' amount and the kinds of posts.
 * Amounts that only change the mix apply at once; counts that need new loads apply when the screen is left.
 */
public class FeedSettingsActivity extends UniversalFragment {

    private static final int ID_PRESET_MINE = 1;
    private static final int ID_PRESET_BALANCED = 2;
    private static final int ID_PRESET_DISCOVER = 3;
    private static final int ID_RECOMMENDED = 4;

    // ready styles: {recommendations on, rec every, similar channels, posts per similar channel}
    private static final int[] BALANCED = {1, 3, 24, 3};
    private static final int[] DISCOVER = {1, 1, 40, 4};

    /** How often a similar channel's post comes: a post after every N own ones. */
    private static final int[] OFTEN = {6, 4, 3, 2, 1};

    private FeedMixPreview preview;
    private int startPosts, startChannels, startRecPosts;
    private boolean startRecs;


    @Override
    public View createView(Context context) {
        super.createView(context);
        // rounded section cards inset from the screen edges, as on the other settings screens
        listView.setSections();
        return fragmentView;
    }

    @Override
    public boolean onFragmentCreate() {
        startPosts = SolegramConfig.feedPostsPerChannel;
        startChannels = SolegramConfig.feedRecChannels;
        startRecPosts = SolegramConfig.feedRecPosts;
        startRecs = SolegramConfig.feedRecommendations;
        return super.onFragmentCreate();
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.SG_FeedSettings);
    }

    private static int preset() {
        if (!SolegramConfig.feedRecommendations) {
            return ID_PRESET_MINE;
        }
        if (same(BALANCED)) {
            return ID_PRESET_BALANCED;
        }
        if (same(DISCOVER)) {
            return ID_PRESET_DISCOVER;
        }
        return 0;
    }

    private static boolean same(int[] p) {
        return SolegramConfig.feedRecEvery == p[1] && SolegramConfig.feedRecChannels == p[2] && SolegramConfig.feedRecPosts == p[3];
    }

    private static int oftenIndex() {
        int best = 0;
        for (int i = 0; i < OFTEN.length; i++) {
            if (Math.abs(OFTEN[i] - SolegramConfig.feedRecEvery) < Math.abs(OFTEN[best] - SolegramConfig.feedRecEvery)) {
                best = i;
            }
        }
        return best;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (preview == null) {
            preview = new FeedMixPreview(getContext());
        }
        items.add(UItem.asCustom(preview));
        items.add(UItem.asShadow(null));

        final int preset = preset();
        items.add(UItem.asHeader(getString(R.string.SG_FeedStyle)));
        items.add(UItem.asRadio2(ID_PRESET_MINE, getString(R.string.SG_FeedPresetMine), getString(R.string.SG_FeedPresetMineInfo)).setChecked(preset == ID_PRESET_MINE));
        items.add(UItem.asRadio2(ID_PRESET_BALANCED, getString(R.string.SG_FeedPresetBalanced), getString(R.string.SG_FeedPresetBalancedInfo)).setChecked(preset == ID_PRESET_BALANCED));
        items.add(UItem.asRadio2(ID_PRESET_DISCOVER, getString(R.string.SG_FeedPresetDiscover), getString(R.string.SG_FeedPresetDiscoverInfo)).setChecked(preset == ID_PRESET_DISCOVER));
        items.add(UItem.asShadow(getString(R.string.SG_FeedPresetCustom)));

        items.add(UItem.asHeader(getString(R.string.SG_FeedRecHeader)));
        items.add(UItem.asCheck(ID_RECOMMENDED, getString(R.string.SG_FeedRecommendations)).setChecked(SolegramConfig.feedRecommendations));
        if (SolegramConfig.feedRecommendations) {
            items.add(UItem.asHeader(getString(R.string.SG_FeedRecOften)));
            items.add(UItem.asSlideView(new String[]{
                getString(R.string.SG_FeedOftenRare),
                getString(R.string.SG_FeedOftenSometimes),
                getString(R.string.SG_FeedOftenOften),
                getString(R.string.SG_FeedOftenVery),
                getString(R.string.SG_FeedOftenEvery)
            }, oftenIndex(), i -> {
                if (OFTEN[i] != SolegramConfig.feedRecEvery) {
                    SolegramConfig.feedRecEvery = OFTEN[i];
                    save("feedRecEvery", OFTEN[i]);
                    changedMix();
                }
            }));
            items.add(UItem.asHeader(getString(R.string.SG_FeedRecChannels)));
            items.add(UItem.asIntSlideView(1, 4, SolegramConfig.feedRecChannels, 40, v -> String.valueOf(v), v -> {
                if (v != SolegramConfig.feedRecChannels) {
                    SolegramConfig.feedRecChannels = v;
                    save("feedRecChannels", v);
                    changedCounts();
                }
            }));
            items.add(UItem.asHeader(getString(R.string.SG_FeedRecPosts)));
            items.add(UItem.asIntSlideView(1, 1, SolegramConfig.feedRecPosts, 6, v -> String.valueOf(v), v -> {
                if (v != SolegramConfig.feedRecPosts) {
                    SolegramConfig.feedRecPosts = v;
                    save("feedRecPosts", v);
                    changedCounts();
                }
            }));
        }
        items.add(UItem.asShadow(getString(R.string.SG_FeedRecommendationsInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_FeedOwnPosts)));
        items.add(UItem.asIntSlideView(1, 3, SolegramConfig.feedPostsPerChannel, 20, v -> String.valueOf(v), v -> {
            if (v != SolegramConfig.feedPostsPerChannel) {
                SolegramConfig.feedPostsPerChannel = v;
                save("feedPostsPerChannel", v);
                changedCounts();
            }
        }));
        items.add(UItem.asShadow(getString(R.string.SG_FeedOwnPostsInfo)));

        final String[] amounts = {
            getString(R.string.SG_FeedAmountAll),
            getString(R.string.SG_FeedAmountHalf),
            getString(R.string.SG_FeedAmountNone)
        };
        items.add(UItem.asHeader(getString(R.string.SG_FeedKindMedia)));
        items.add(UItem.asSlideView(amounts, SolegramConfig.feedMediaPosts, i -> kind("feedMediaPosts", i)));
        items.add(UItem.asHeader(getString(R.string.SG_FeedKindText)));
        items.add(UItem.asSlideView(amounts, SolegramConfig.feedTextPosts, i -> kind("feedTextPosts", i)));
        items.add(UItem.asHeader(getString(R.string.SG_FeedKindReposts)));
        items.add(UItem.asSlideView(amounts, SolegramConfig.feedReposts, i -> kind("feedReposts", i)));
        items.add(UItem.asShadow(getString(R.string.SG_FeedKindsInfo)));
    }

    private void kind(String key, int value) {
        final int now = "feedMediaPosts".equals(key) ? SolegramConfig.feedMediaPosts : "feedTextPosts".equals(key) ? SolegramConfig.feedTextPosts : SolegramConfig.feedReposts;
        if (now == value) {
            return;
        }
        if ("feedMediaPosts".equals(key)) {
            SolegramConfig.feedMediaPosts = value;
        } else if ("feedTextPosts".equals(key)) {
            SolegramConfig.feedTextPosts = value;
        } else {
            SolegramConfig.feedReposts = value;
        }
        save(key, value);
        changedMix();
    }

    /** A slider's value: kept in the field and written in the background (no reload of every setting per step). */
    private static void save(String key, int value) {
        SolegramConfig.prefs().edit().putInt(key, value).apply();
    }

    /** The style radios follow the sliders in place: the list itself is never rebuilt while a slider moves. */
    private void syncPresets() {
        if (listView == null) {
            return;
        }
        final int preset = preset();
        for (int i = 0; i < listView.getChildCount(); i++) {
            final View child = listView.getChildAt(i);
            if (child instanceof org.telegram.ui.Cells.RadioButtonCell) {
                final org.telegram.ui.Cells.RadioButtonCell cell = (org.telegram.ui.Cells.RadioButtonCell) child;
                if (cell.itemId == ID_PRESET_MINE || cell.itemId == ID_PRESET_BALANCED || cell.itemId == ID_PRESET_DISCOVER) {
                    cell.setChecked(cell.itemId == preset, true);
                }
            }
        }
        if (listView.adapter != null) {
            // the items keep the state too, so a row scrolled back in shows it right
            for (int i = 0; i < listView.adapter.getItemCount(); i++) {
                final UItem item = listView.adapter.getItem(i);
                if (item != null && (item.id == ID_PRESET_MINE || item.id == ID_PRESET_BALANCED || item.id == ID_PRESET_DISCOVER)) {
                    final boolean checked = item.id == preset;
                    if (item.checked != checked) {
                        item.checked = checked;
                        // a row kept off screen (the list's cache) is bound again; the visible ones animated above
                        if (listView.findViewHolderForAdapterPosition(i) == null) {
                            listView.adapter.notifyItemChanged(i);
                        }
                    }
                }
            }
        }
    }

    private final Runnable applyMix = () -> FeedController.getInstance(currentAccount).applySettings(false, false);

    /** Only the mix changed: the Feed's list is put together again (debounced, nothing is loaded). */
    private void changedMix() {
        if (preview != null) {
            preview.refresh();
        }
        AndroidUtilities.cancelRunOnUIThread(applyMix);
        AndroidUtilities.runOnUIThread(applyMix, 400);
        syncPresets();
    }

    /** A count changed: loaded when the screen is left; the picture changes now. */
    private void changedCounts() {
        if (preview != null) {
            preview.refresh();
        }
        syncPresets();
    }

    private final Runnable relist = () -> {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    };

    private void applyPreset(int[] p) {
        SolegramConfig.putBoolean("feedRecommendations", p[0] != 0);
        SolegramConfig.putInt("feedRecEvery", p[1]);
        SolegramConfig.putInt("feedRecChannels", p[2]);
        SolegramConfig.putInt("feedRecPosts", p[3]);
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_PRESET_MINE) {
            SolegramConfig.putBoolean("feedRecommendations", false);
        } else if (item.id == ID_PRESET_BALANCED) {
            applyPreset(BALANCED);
        } else if (item.id == ID_PRESET_DISCOVER) {
            applyPreset(DISCOVER);
        } else if (item.id == ID_RECOMMENDED) {
            SolegramConfig.putBoolean("feedRecommendations", !SolegramConfig.feedRecommendations);
        } else {
            return;
        }
        if (preview != null) {
            preview.refresh();
        }
        AndroidUtilities.cancelRunOnUIThread(relist);
        relist.run();
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    @Override
    public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(applyMix);
        AndroidUtilities.cancelRunOnUIThread(relist);
        final FeedController feed = FeedController.getInstance(currentAccount);
        if (startRecs != SolegramConfig.feedRecommendations) {
            feed.onRecommendationsSwitched();
        }
        final boolean followed = startPosts != SolegramConfig.feedPostsPerChannel;
        final boolean recs = SolegramConfig.feedRecommendations
            && (startChannels != SolegramConfig.feedRecChannels || startRecPosts != SolegramConfig.feedRecPosts);
        feed.applySettings(followed, recs);
        super.onFragmentDestroy();
    }
}
