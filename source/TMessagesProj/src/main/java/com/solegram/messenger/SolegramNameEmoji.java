/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.util.SparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

/**
 * An emoji next to the user's own name, like Premium's emoji status, but kept on this device: Solegram shows it
 * wherever the user's name is drawn with a status (profile, settings, member lists), nobody else sees it, and it
 * works without Premium. The emoji is put into the user's own {@link TLGen_User} object without its flag, so it is
 * never saved or sent; the status the server gave is kept aside and comes back when the emoji is removed.
 */
public final class SolegramNameEmoji {

    /** Our emoji, told apart from a status the server gave. */
    public static final class LocalStatus extends TLRPC.TL_emojiStatus {
        LocalStatus(long documentId) {
            this.document_id = documentId;
        }
    }

    /** The account's own status from the server, per account, while ours is shown instead. */
    private static final SparseArray<TLRPC.EmojiStatus> serverStatus = new SparseArray<>();

    private SolegramNameEmoji() {
    }

    /** The account's custom emoji document id, 0 = none. */
    public static long get(int account) {
        return SolegramOwnProfile.ofAccount(account).nameEmoji;
    }

    /** Saves the account's choice and shows it at once (each account has its own). */
    public static void set(int account, long documentId) {
        if (documentId == 0) {
            SolegramOwnProfile.edit(account).remove(SolegramOwnProfile.NAME_EMOJI).apply();
        } else {
            SolegramOwnProfile.edit(account).putLong(SolegramOwnProfile.NAME_EMOJI, documentId).apply();
        }
        SolegramNameEmojiShare.scheduleSync(); // other Solegram users see it through Solegram's cloud
        AndroidUtilities.runOnUIThread(() -> {
            if (!UserConfig.isValidAccount(account)) {
                return;
            }
            final UserConfig config = UserConfig.getInstance(account);
            final TLGen_User current = config.getCurrentUser();
            apply(account, current);
            final TLGen_User cached = MessagesController.getInstance(account).getUser(config.getClientUserId());
            if (cached != current) {
                apply(account, cached);
            }
            if (current != null) {
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.userEmojiStatusUpdated, current);
            }
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_EMOJI_STATUS);
        });
    }

    /**
     * Puts our emoji into the account's own user (or takes it back out); any other user is left alone.
     * Called wherever the app takes in the own user.
     */
    public static void apply(int account, TLGen_User user) {
        if (user == null || account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT || !user.self && user.id != UserConfig.getInstance(account).getClientUserId()) {
            return;
        }
        // by the user's id: while the account logs in its config doesn't know the new user yet
        final long id = SolegramOwnProfile.ofUser(user.id).nameEmoji;
        synchronized (serverStatus) {
            if (id != 0) {
                if (user.emoji_status instanceof LocalStatus) {
                    if (((LocalStatus) user.emoji_status).document_id == id) {
                        return;
                    }
                } else {
                    serverStatus.put(account, user.emoji_status);
                }
                user.emoji_status = new LocalStatus(id);
            } else if (user.emoji_status instanceof LocalStatus) {
                user.emoji_status = serverStatus.get(account);
                serverStatus.remove(account);
            }
        }
    }
}
