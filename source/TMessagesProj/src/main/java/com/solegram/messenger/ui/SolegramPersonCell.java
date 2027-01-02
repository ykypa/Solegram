/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import android.content.Context;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.solegram.messenger.SolegramFilterEngine;
import com.solegram.messenger.SolegramMessageFilters;
import com.solegram.messenger.SolegramPeerFinder;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Stories.StoriesListPlaceProvider;

/** Row of a person (or a channel, a group) chosen for a filter or offered to be: avatar, name, @username or id, a tick or a cross. */
public class SolegramPersonCell extends FrameLayout {

    private final UserCell cell;
    private final ImageView remove;

    public SolegramPersonCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        cell = new UserCell(context, 6, 3, false, resourcesProvider) {
            @Override
            public void openStory(long dialogId, Runnable onDone) {
                // (UserCell takes its parent for the list; here the list is one view further up)
                final BaseFragment fragment = LaunchActivity.getLastFragment();
                final android.view.ViewParent list = SolegramPersonCell.this.getParent();
                if (fragment != null && list instanceof RecyclerListView) {
                    fragment.getOrCreateStoryViewer().doOnAnimationReady(onDone);
                    fragment.getOrCreateStoryViewer().open(getContext(), dialogId, StoriesListPlaceProvider.of((RecyclerListView) list));
                }
            }
        };
        cell.setFocusable(false);
        addView(cell, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        remove = new ImageView(context);
        remove.setScaleType(ImageView.ScaleType.CENTER);
        remove.setImageResource(R.drawable.msg_close);
        remove.setContentDescription(LocaleController.getString(R.string.Delete));
        ThemeBind.colorFilter(remove, Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider, PorterDuff.Mode.SRC_IN);
        remove.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), 1));
        addView(remove, LayoutHelper.createFrame(48, 48, Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT), 6, 0, 6, 0));
    }

    private void set(UItem item, boolean divider) {
        cell.setData(item.object, item.text, item.subtext, 0, divider);
        cell.setChecked(item.checked, false);
        remove.setVisibility(item.clickCallback != null ? VISIBLE : GONE);
        remove.setOnClickListener(item.clickCallback);
        remove.setClickable(item.clickCallback != null);
        setContentDescription(TextUtils.isEmpty(item.subtext) ? item.text : item.text + ", " + item.subtext);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), heightMeasureSpec);
    }

    public static class Factory extends UItem.UItemFactory<SolegramPersonCell> {
        static {
            setup(new Factory());
        }

        @Override
        public SolegramPersonCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new SolegramPersonCell(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((SolegramPersonCell) view).set(item, divider);
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.id == b.id && a.dialogId == b.dialogId;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.checked == b.checked && a.object == b.object && TextUtils.equals(a.text, b.text) && TextUtils.equals(a.subtext, b.subtext);
        }

        /** Someone in a rule; {@code onRemove} puts a cross on the row. */
        public static UItem of(int id, int account, SolegramFilterEngine.Person person, OnClickListener onRemove) {
            final MessagesController mc = MessagesController.getInstance(account);
            TLObject peer = person.id > 0 ? mc.getUser(person.id) : mc.getChat(-person.id);
            String username = person.username;
            if (peer == null) {
                // not loaded, or never met: drawn from what the rule remembers
                peer = stub(person);
            } else {
                final String now = usernameOf(peer);
                if (!TextUtils.isEmpty(now)) {
                    username = now;
                }
            }
            final UItem item = row(id, person.id, peer, SolegramMessageFilters.personName(account, person), username);
            if (TextUtils.isEmpty(person.name) && TextUtils.isEmpty(username) && SolegramMessageFilters.peerName(account, person.id) == null) {
                item.subtext = LocaleController.getString(R.string.SG_PeopleUnknown); // the name already says the id
            }
            item.clickCallback = onRemove;
            return item;
        }

        /** Someone found by a search. */
        public static UItem of(int id, TLObject peer, boolean checked) {
            final UItem item = row(id, SolegramPeerFinder.idOf(peer), peer, nameOf(peer), usernameOf(peer));
            item.checked = checked;
            return item;
        }

        private static UItem row(int id, long peerId, TLObject peer, String name, String username) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.id = id;
            item.dialogId = peerId;
            item.object = peer;
            item.text = name;
            item.subtext = TextUtils.isEmpty(username) ? "ID " + peerId : "@" + username;
            return item;
        }
    }

    public static String nameOf(TLObject peer) {
        if (peer instanceof TLGen_User) {
            return UserObject.getUserName((TLGen_User) peer);
        }
        return peer instanceof TLGen_Chat && ((TLGen_Chat) peer).title != null ? ((TLGen_Chat) peer).title : "";
    }

    public static String usernameOf(TLObject peer) {
        return peer instanceof TLGen_User ? UserObject.getPublicUsername((TLGen_User) peer)
            : peer instanceof TLGen_Chat ? ChatObject.getPublicUsername((TLGen_Chat) peer) : null;
    }

    private static TLObject stub(SolegramFilterEngine.Person person) {
        final String name = !TextUtils.isEmpty(person.name) ? person.name : !TextUtils.isEmpty(person.username) ? person.username : "ID";
        if (person.id > 0) {
            final TLGen_User_user user = new TLGen_User_user();
            user.id = person.id;
            user.first_name = name;
            return user;
        }
        final TLGen_Chat_channel chat = new TLGen_Chat_channel();
        chat.id = -person.id;
        chat.title = name;
        return chat;
    }
}
