/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;

import com.solegram.messenger.SolegramFilterEngine;
import com.solegram.messenger.SolegramFilterEngine.Person;
import com.solegram.messenger.SolegramHiddenChats;
import com.solegram.messenger.SolegramPeerFinder;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;

/**
 * Choosing people for a message filter, also ones the user has no chat with: recent chats and contacts, a search over
 * everyone this phone knows and over the whole of Telegram, and a pasted @username, link or numeric id. An id Telegram
 * tells nothing about can still be added: a filter needs nothing but the id.
 */
public class SolegramPeoplePickerActivity extends UniversalFragment {

    private static final int ID_PERSON = 1;
    private static final int ID_ADD_BY_ID = 2;

    private static final int MAX_RECENT = 30;
    private static final int MAX_LOCAL = 40;

    private final ArrayList<Person> chosen;
    private final Utilities.Callback<Person> onSource;

    private ActionBarMenuItem searchItem;
    private boolean searchOpened;
    private String query = "";
    /** Raised with every change of the text: late answers for the old one are dropped. */
    private int searchId;
    private int requestId;
    private final ArrayList<TLObject> local = new ArrayList<>();
    private final ArrayList<TLObject> global = new ArrayList<>();
    private boolean loading;
    private SolegramPeerFinder.Target target;
    private TLObject targetPeer;
    private boolean targetLoading;
    /** Chosen before the screen opened, on top; ticking rows does not move them. */
    private final ArrayList<Person> chosenBefore = new ArrayList<>();

    private SolegramPeoplePickerActivity(ArrayList<Person> chosen, Utilities.Callback<Person> onSource) {
        this.chosen = chosen;
        this.onSource = onSource;
        if (chosen != null) {
            chosenBefore.addAll(chosen);
        }
    }

    /** Ticks people on and off in the given list right away. */
    public static SolegramPeoplePickerActivity people(ArrayList<Person> chosen) {
        return new SolegramPeoplePickerActivity(chosen, null);
    }

    /** Picks one channel (or a person, a group) that messages are forwarded from, and closes. */
    public static SolegramPeoplePickerActivity source(Utilities.Callback<Person> onSource) {
        return new SolegramPeoplePickerActivity(null, onSource);
    }

    @Override
    protected CharSequence getTitle() {
        return getString(onSource != null ? R.string.SG_PeopleSourceTitle : R.string.SG_PeopleTitle);
    }

    @Override
    public View createView(Context context) {
        super.createView(context);
        listView.setSections();
        searchItem = actionBar.createMenu().addItem(0, R.drawable.outline_header_search).setIsSearchField(true).setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public boolean canCollapseSearch() {
                // the field is open from the start: Back clears it first, then leaves the screen
                if (!TextUtils.isEmpty(searchItem.getSearchField().getText())) {
                    searchItem.setSearchFieldText("", false);
                } else {
                    finishFragment();
                }
                return false;
            }

            @Override
            public void onTextChanged(EditText editText) {
                search(editText.getText().toString());
            }
        });
        searchItem.setSearchFieldHint(getString(R.string.SG_PeopleSearchHint));
        searchItem.setContentDescription(getString(R.string.Search));
        if (searchOpened) {
            // the screen was made again (rotation, another theme): the field is open with the text the list is for
            final ActionBarMenuItem item = searchItem;
            final String typed = query;
            AndroidUtilities.runOnUIThread(() -> {
                if (item == searchItem && !item.isSearchFieldVisible()) {
                    item.openSearch(false);
                    item.setSearchFieldText(typed, false);
                }
            });
        }
        return fragmentView;
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (isOpen && !backward && searchItem != null && !searchItem.isSearchFieldVisible()) {
            searchOpened = true;
            searchItem.openSearch(false);
        }
    }

    @Override
    public void onFragmentDestroy() {
        searchId++;
        AndroidUtilities.cancelRunOnUIThread(globalSearch);
        AndroidUtilities.cancelRunOnUIThread(targetSearch);
        AndroidUtilities.cancelRunOnUIThread(localSearch);
        cancelRequest();
        super.onFragmentDestroy();
    }

    private void refresh() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    // region Searching

    private void search(String text) {
        text = text == null ? "" : text.trim();
        if (text.equals(query)) {
            return;
        }
        query = text;
        searchId++;
        AndroidUtilities.cancelRunOnUIThread(globalSearch);
        cancelRequest();
        local.clear();
        global.clear();
        loading = false;
        target = SolegramPeerFinder.parse(query);
        AndroidUtilities.cancelRunOnUIThread(targetSearch);
        AndroidUtilities.cancelRunOnUIThread(localSearch);
        final TLObject known = SolegramPeerFinder.peek(currentAccount, target);
        targetPeer = allowed(known) ? known : null;
        targetLoading = target != null && known == null;
        if (targetLoading) {
            // only once the typing stops: Telegram allows few username look-ups, and every letter was one
            AndroidUtilities.runOnUIThread(targetSearch, 600);
        }
        if (!nameQuery().isEmpty()) {
            loading = true;
            AndroidUtilities.runOnUIThread(localSearch, 120);
            AndroidUtilities.runOnUIThread(globalSearch, 300);
        }
        refresh();
    }

    private final Runnable targetSearch = this::searchTarget;
    private final Runnable localSearch = this::searchLocally;

    private void searchTarget() {
        final int id = searchId;
        SolegramPeerFinder.find(currentAccount, target, peer -> {
            if (id != searchId) {
                return;
            }
            targetLoading = false;
            targetPeer = allowed(peer) ? peer : null;
            refresh();
        });
    }

    private void searchLocally() {
        final String name = nameQuery();
        if (name.isEmpty()) {
            return;
        }
        searchLoaded(name);
        searchDatabase(name, searchId);
        refresh();
    }

    /** What to look for among names and usernames: nothing for an id or a link. */
    private String nameQuery() {
        final String q = query.startsWith("@") ? query.substring(1) : query;
        // "id123" may be an id and the start of a name or a username as well
        final boolean alsoName = query.startsWith("@") || target != null && target.id != 0 && Character.isLetter(query.charAt(0)) && query.indexOf('/') < 0 && query.indexOf(':') < 0;
        return target != null && !alsoName ? "" : q.trim();
    }

    /** People loaded in the app: contacts, chats, members seen in groups. */
    private void searchLoaded(String name) {
        final String q = name.toLowerCase(), latin = AndroidUtilities.translitSafe(q);
        final MessagesController mc = getMessagesController();
        for (TLRPC.User user : mc.getUsers().values()) {
            if (local.size() >= MAX_LOCAL) {
                break;
            }
            final String full = ((user.first_name == null ? "" : user.first_name) + " " + (user.last_name == null ? "" : user.last_name)).trim();
            if (matches(full, UserObject.getPublicUsername(user), q, latin)) {
                addLocal(user);
            }
        }
        for (TLRPC.Chat chat : mc.getChats().values()) {
            if (local.size() >= MAX_LOCAL * 3 / 2) {
                break;
            }
            if (matches(chat.title, ChatObject.getPublicUsername(chat), q, latin)) {
                addLocal(chat);
            }
        }
        sortLocal();
    }

    private static boolean matches(String name, String username, String q, String latin) {
        if (username != null && username.toLowerCase().startsWith(q)) {
            return true;
        }
        if (TextUtils.isEmpty(name)) {
            return false;
        }
        final String n = name.toLowerCase();
        if (n.startsWith(q) || n.contains(" " + q)) {
            return true;
        }
        final String nameLatin = AndroidUtilities.translitSafe(n);
        return !TextUtils.isEmpty(latin) && nameLatin != null && (nameLatin.startsWith(latin) || nameLatin.contains(" " + latin));
    }

    private void searchDatabase(String name, int id) {
        final int account = currentAccount;
        getMessagesStorage().getStorageQueue().postRunnable(() -> {
            final ArrayList<Object> found = new ArrayList<>();
            try {
                org.telegram.messenger.MessagesStorage.getInstance(account).localSearch(DialogsActivity.DIALOGS_TYPE_DEFAULT, name.toLowerCase(),
                    found, new ArrayList<>(), new ArrayList<>(), null, -1);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (id != searchId || found.isEmpty()) {
                    return;
                }
                for (Object o : found) {
                    if (o instanceof TLRPC.User) {
                        getMessagesController().putUser((TLRPC.User) o, true);
                        addLocal((TLRPC.User) o);
                    } else if (o instanceof TLRPC.Chat) {
                        getMessagesController().putChat((TLRPC.Chat) o, true);
                        addLocal((TLRPC.Chat) o);
                    }
                }
                sortLocal();
                removeLocalFromGlobal();
                refresh();
            });
        });
    }

    private final Runnable globalSearch = this::searchGlobally;

    private void searchGlobally() {
        final String name = nameQuery();
        if (name.isEmpty()) {
            return;
        }
        final int id = searchId;
        final TLRPC.TL_contacts_search req = new TLRPC.TL_contacts_search();
        req.q = name;
        req.limit = 50;
        requestId = getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (id != searchId) {
                return;
            }
            requestId = 0;
            loading = false;
            if (response instanceof TLRPC.TL_contacts_found) {
                final TLRPC.TL_contacts_found res = (TLRPC.TL_contacts_found) response;
                getMessagesController().putUsers(res.users, false);
                getMessagesController().putChats(res.chats, false);
                getMessagesStorage().putUsersAndChats(res.users, res.chats, true, true);
                addFound(res.my_results);
                addFound(res.results);
                removeLocalFromGlobal();
            }
            refresh();
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private void cancelRequest() {
        if (requestId != 0) {
            getConnectionsManager().cancelRequest(requestId, true);
            requestId = 0;
        }
    }

    private void addFound(ArrayList<TLRPC.Peer> peers) {
        for (TLRPC.Peer peer : peers) {
            final TLObject found = getMessagesController().getUserOrChat(DialogObject.getPeerDialogId(peer));
            if (allowed(found) && !has(global, found)) {
                global.add(found);
            }
        }
    }

    private void addLocal(TLObject peer) {
        if (allowed(peer) && !has(local, peer)) {
            local.add(peer);
        }
    }

    private void removeLocalFromGlobal() {
        for (int i = global.size() - 1; i >= 0; i--) {
            if (has(local, global.get(i))) {
                global.remove(i);
            }
        }
    }

    private static boolean has(ArrayList<TLObject> list, TLObject peer) {
        final long id = SolegramPeerFinder.idOf(peer);
        for (int i = 0, n = list.size(); i < n; i++) {
            if (SolegramPeerFinder.idOf(list.get(i)) == id) {
                return true;
            }
        }
        return false;
    }

    /** People first when choosing people, channels first when choosing where messages come from. */
    private void sortLocal() {
        Collections.sort(local, (a, b) -> Integer.compare(order(a), order(b)));
    }

    private int order(TLObject peer) {
        final boolean user = peer instanceof TLRPC.User;
        if (onSource != null) {
            return user ? 2 : ChatObject.isChannelAndNotMegaGroup((TLRPC.Chat) peer) ? 0 : 1;
        }
        return user ? ((TLRPC.User) peer).contact ? 0 : 1 : 2;
    }

    /** Not the user themselves (own messages are never filtered), not deleted accounts, old groups or hidden chats. */
    private boolean allowed(TLObject peer) {
        if (peer == null || SolegramHiddenChats.isHiddenPeer(currentAccount, peer)) {
            return false;
        }
        if (peer instanceof TLRPC.User) {
            final TLRPC.User user = (TLRPC.User) peer;
            return user.id != getUserConfig().getClientUserId() && !UserObject.isDeleted(user);
        }
        return peer instanceof TLRPC.Chat && ((TLRPC.Chat) peer).migrated_to == null && !TextUtils.isEmpty(((TLRPC.Chat) peer).title)
            && !ChatObject.isMonoForum((TLRPC.Chat) peer);
    }
    // endregion

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (query.isEmpty()) {
            fillStart(items);
            return;
        }
        if (target != null) {
            items.add(UItem.asHeader(getString(R.string.SG_PeopleExact)));
            if (targetPeer != null) {
                items.add(row(targetPeer));
                items.add(UItem.asShadow(null));
            } else if (targetLoading) {
                items.add(UItem.asShadow(getString(R.string.SG_PeopleSearching)));
            } else if (target.id != 0) {
                items.add(UItem.asButton(ID_ADD_BY_ID, R.drawable.msg_contact_add, formatString(R.string.SG_PeopleAddById, String.valueOf(target.id))).accent());
                items.add(UItem.asShadow(getString(R.string.SG_PeopleAddByIdInfo)));
            } else {
                items.add(UItem.asShadow(getString(R.string.SG_PeopleNotFound)));
            }
        }
        boolean any = target != null;
        any |= section(items, getString(R.string.SG_PeopleLocal), local);
        any |= section(items, getString(R.string.GlobalSearch), global);
        if (loading) {
            items.add(UItem.asShadow(getString(R.string.SG_PeopleSearching)));
        } else if (!any) {
            items.add(UItem.asShadow(getString(R.string.SG_PeopleNotFound)));
        }
    }

    private void fillStart(ArrayList<UItem> items) {
        final MessagesController mc = getMessagesController();
        final HashSet<Long> shown = new HashSet<>();
        if (!chosenBefore.isEmpty()) {
            items.add(UItem.asHeader(getString(R.string.SG_PeopleChosen)));
            for (Person p : chosenBefore) {
                final UItem item = SolegramPersonCell.Factory.of(ID_PERSON, currentAccount, p, null);
                item.checked = isChosen(p.id);
                items.add(item);
                shown.add(p.id);
            }
            items.add(UItem.asShadow(null));
        }
        final ArrayList<TLObject> recent = new ArrayList<>();
        for (TLRPC.Dialog d : mc.getAllDialogs()) {
            if (recent.size() >= MAX_RECENT) {
                break;
            }
            final TLObject peer = d == null || DialogObject.isEncryptedDialog(d.id) ? null : mc.getUserOrChat(d.id);
            final boolean fits = onSource != null ? peer instanceof TLRPC.Chat && ChatObject.isChannelAndNotMegaGroup((TLRPC.Chat) peer) : peer instanceof TLRPC.User;
            if (fits && allowed(peer) && shown.add(d.id)) {
                recent.add(peer);
            }
        }
        section(items, getString(R.string.SG_PeopleRecent), recent);
        if (onSource == null) {
            final ArrayList<TLObject> contacts = new ArrayList<>();
            for (TLRPC.TL_contact contact : new ArrayList<>(getContactsController().contacts)) {
                final TLRPC.User user = mc.getUser(contact.user_id);
                if (allowed(user) && shown.add(user.id)) {
                    contacts.add(user);
                }
            }
            Collections.sort(contacts, (a, b) -> SolegramPersonCell.nameOf(a).compareToIgnoreCase(SolegramPersonCell.nameOf(b)));
            section(items, getString(R.string.Contacts), contacts);
        }
        items.add(UItem.asShadow(getString(onSource != null ? R.string.SG_PeopleSourceInfo : R.string.SG_PeopleInfo)));
    }

    private boolean section(ArrayList<UItem> items, String title, ArrayList<TLObject> peers) {
        final long skip = query.isEmpty() ? 0 : SolegramPeerFinder.idOf(targetPeer);
        boolean any = false;
        for (TLObject peer : peers) {
            if (SolegramPeerFinder.idOf(peer) == skip) {
                continue;
            }
            if (!any) {
                items.add(UItem.asHeader(title));
                any = true;
            }
            items.add(row(peer));
        }
        if (any) {
            items.add(UItem.asShadow(null));
        }
        return any;
    }

    private UItem row(TLObject peer) {
        return SolegramPersonCell.Factory.of(ID_PERSON, peer, isChosen(SolegramPeerFinder.idOf(peer)));
    }

    private boolean isChosen(long id) {
        if (chosen != null) {
            for (Person p : chosen) {
                if (p.id == id) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_ADD_BY_ID && target != null) {
            pick(new Person(target.id, "", ""));
        } else if (item.id == ID_PERSON) {
            final TLObject peer = getMessagesController().getUserOrChat(item.dialogId);
            Person known = null;
            for (Person p : chosenBefore) {
                if (p.id == item.dialogId) {
                    known = p;
                }
            }
            pick(known != null && peer == null ? known : new Person(item.dialogId, SolegramPersonCell.nameOf(peer != null ? peer : (TLObject) item.object),
                SolegramPersonCell.usernameOf(peer != null ? peer : (TLObject) item.object)));
        }
    }

    private void pick(Person person) {
        if (onSource != null) {
            onSource.run(person);
            finishFragment();
            return;
        }
        if (isChosen(person.id)) {
            for (int i = chosen.size() - 1; i >= 0; i--) {
                if (chosen.get(i).id == person.id) {
                    chosen.remove(i);
                }
            }
        } else if (chosen.size() >= SolegramFilterEngine.MAX_PEOPLE) {
            BulletinFactory.of(this).createErrorBulletin(formatString(R.string.SG_PeopleTooMany, SolegramFilterEngine.MAX_PEOPLE)).show();
            return;
        } else {
            chosen.add(person);
            if (TextUtils.isEmpty(person.name)) {
                // added by id alone: there is no row to show a tick on
                BulletinFactory.of(this).createSimpleBulletin(R.raw.done, formatString(R.string.SG_PeopleAdded, String.valueOf(person.id))).show();
                chosenBefore.add(person);
                searchItem.setSearchFieldText("", false);
            }
        }
        refresh();
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
