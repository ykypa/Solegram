/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import org.telegram.tgnet.TLRPC;

/**
 * The colours of the user's own name and profile (and their emoji patterns), like Premium's, but kept on this
 * device: Telegram's own colour screen saves here when the account has no Premium, and the app draws the user with
 * them wherever it asks for the user's colours. The profile's colour and emoji also go onto the Solegram profile
 * card, so others with Solegram see them (see SolegramProfileCard). Each account has its own (SolegramOwnProfile):
 * the values are read with {@code SolegramOwnProfile.ofAccount(account)} / {@code ofUser(user.id)}.
 */
public final class SolegramSelfColors {

    private SolegramSelfColors() {
    }

    /** Whether the user's own colours come from here (for this user object: the account it is «self» in). */
    public static boolean applies(TLRPC.User user) {
        return user != null && user.self && SolegramOwnProfile.ofUser(user.id).colorsSet;
    }

    /** The name's own colours (0, 0: back to the palette colour). */
    public static void saveNameCustomColors(int account, int c1, int c2) {
        SolegramOwnProfile.edit(account).putInt(SolegramOwnProfile.NAME_CUSTOM_1, c1).putInt(SolegramOwnProfile.NAME_CUSTOM_2, c2).apply();
        SolegramNameEmojiShare.scheduleSync(); // own colours are part of the shared look: the cloud gets them now
    }

    /** The profile's own colours (0, 0: back to the palette colour). */
    public static void saveCustomColors(int account, int c1, int c2) {
        SolegramOwnProfile.edit(account).putInt(SolegramOwnProfile.CUSTOM_1, c1).putInt(SolegramOwnProfile.CUSTOM_2, c2).apply();
        SolegramNameEmojiShare.scheduleSync(); // own colours are part of the shared look: the cloud gets them now
    }

    public static void save(int account, int nameColor, long nameEmoji, int profileColor, long profileEmoji) {
        SolegramOwnProfile.edit(account)
            .putBoolean(SolegramOwnProfile.COLORS_SET, true)
            .putInt(SolegramOwnProfile.COLOR_NAME, nameColor)
            .putLong(SolegramOwnProfile.COLOR_NAME_EMOJI, nameEmoji)
            .putInt(SolegramOwnProfile.COLOR_PROFILE, profileColor)
            .putLong(SolegramOwnProfile.COLOR_PROFILE_EMOJI, profileEmoji)
            .apply();
    }

    /** Back to the colours the account really has. */
    public static void reset(int account) {
        SolegramOwnProfile.edit(account)
            .remove(SolegramOwnProfile.COLORS_SET)
            .remove(SolegramOwnProfile.COLOR_NAME).remove(SolegramOwnProfile.COLOR_NAME_EMOJI)
            .remove(SolegramOwnProfile.COLOR_PROFILE).remove(SolegramOwnProfile.COLOR_PROFILE_EMOJI)
            .remove(SolegramOwnProfile.CUSTOM_1).remove(SolegramOwnProfile.CUSTOM_2)
            .remove(SolegramOwnProfile.NAME_CUSTOM_1).remove(SolegramOwnProfile.NAME_CUSTOM_2)
            .apply();
        SolegramNameEmojiShare.scheduleSync(); // others stop seeing them too
    }

    /** The profile colour made of someone's own colours (the own ones from here, others' from their profile card),
     *  or null. UI thread. */
    @androidx.annotation.Nullable
    public static org.telegram.messenger.MessagesController.PeerColor customPeerColor(TLRPC.User user) {
        if (user == null) {
            return null;
        }
        int c1, c2;
        if (user.self) {
            final SolegramOwnProfile.Own me = SolegramOwnProfile.ofUser(user.id);
            c1 = me.custom1;
            c2 = me.custom2;
        } else {
            // their profile card, else the mark in their bio (seen without a banner)
            int[] own = SolegramProfileCard.customColorsOf(user.id);
            if (own == null) {
                final SolegramNameEmojiShare.ProfileLook look = SolegramNameEmojiShare.profileLookOf(user.id);
                if (look != null && look.custom1 != 0 && look.custom2 != 0) {
                    own = new int[]{look.custom1, look.custom2};
                }
            }
            if (own == null) {
                return null;
            }
            c1 = own[0];
            c2 = own[1];
        }
        if (c1 == 0 || c2 == 0) {
            return null;
        }
        return org.telegram.messenger.MessagesController.PeerColor.fromCustom(c1, c2);
    }
}
