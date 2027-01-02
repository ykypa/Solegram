/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.Bulletin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Shapes of round videos for everyone. Telegram shows its shapes only when its server switches them on for the
 * account; here they are always offered, and the shape goes with the message the way Telegram sends it. When the
 * server does not take it (an error, or the shape is gone from the sent message) the round goes as a plain circle, and
 * the next ones carry their shape in the picture itself (RoundVideoExport). Two cameras need the server's word: their
 * frame looks wrong without the metadata.
 */
public final class SolegramRoundShapes {

    private static final String PREFS = "solegram_round_shapes";
    private static final int UNKNOWN = 0, ACCEPTED = 1, REFUSED = 2;
    /** A refusal is checked again after this long. */
    private static final long REFUSED_FOR_MS = 14L * 24 * 60 * 60 * 1000;

    /** random_id of the rounds sent again without their shape. */
    private static final Set<Long> plainAgain = Collections.synchronizedSet(new HashSet<>());

    private SolegramRoundShapes() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static boolean serverOn(int account) {
        return MessagesController.getInstance(account).config.roundVideoEffectsEnabled.get();
    }

    private static int state(int account) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        final SharedPreferences p = prefs();
        final int state = p.getInt("state_" + self, UNKNOWN);
        if (state == REFUSED) {
            final long passed = System.currentTimeMillis() - p.getLong("at_" + self, 0);
            return passed >= 0 && passed < REFUSED_FOR_MS ? REFUSED : UNKNOWN;
        }
        return state;
    }

    private static void setState(int account, int state) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        prefs().edit().putInt("state_" + self, state).putLong("at_" + self, System.currentTimeMillis()).apply();
    }

    /** Both cameras in one round: the message must keep its metadata. */
    public static boolean twoCameras(int account) {
        final int state = state(account);
        return state == ACCEPTED || state != REFUSED && serverOn(account);
    }

    /** The server does not take shapes from this account: they go in the picture. */
    public static boolean inPicture(int account) {
        return state(account) == REFUSED;
    }

    // region Sending

    private static TLRPC.TL_documentAttributeVideo shaped(ArrayList<TLRPC.DocumentAttribute> attributes) {
        if (attributes != null) {
            for (int i = 0; i < attributes.size(); i++) {
                final TLRPC.DocumentAttribute a = attributes.get(i);
                if (a instanceof TLRPC.TL_documentAttributeVideo && a.round_message && ((TLRPC.TL_documentAttributeVideo) a).display_metadata != null) {
                    return (TLRPC.TL_documentAttributeVideo) a;
                }
            }
        }
        return null;
    }

    /** The video of a round is there, with a shape or without. */
    private static boolean isRound(ArrayList<TLRPC.DocumentAttribute> attributes) {
        if (attributes != null) {
            for (int i = 0; i < attributes.size(); i++) {
                if (attributes.get(i) instanceof TLRPC.TL_documentAttributeVideo && attributes.get(i).round_message) {
                    return true;
                }
            }
        }
        return false;
    }

    private static ArrayList<TLRPC.DocumentAttribute> uploaded(TLObject request) {
        if (request instanceof TLRPC.TL_messages_sendMedia && ((TLRPC.TL_messages_sendMedia) request).media instanceof TLRPC.TL_inputMediaUploadedDocument) {
            return ((TLRPC.TL_messages_sendMedia) request).media.attributes;
        }
        return null;
    }

    private static ArrayList<TLRPC.DocumentAttribute> sent(TLRPC.Message message) {
        return message != null && message.media != null && message.media.document != null ? message.media.document.attributes : null;
    }

    /** The request carries a new round with a shape. */
    public static boolean isShaped(TLObject request) {
        return shaped(uploaded(request)) != null;
    }

    /**
     * The error may be about the shape: worth sending the same round without it. Not with two cameras in the frame, which
     * is taller than wide: without the metadata it shows both of them.
     */
    public static boolean canGoPlain(TLObject request, TLRPC.TL_error error) {
        if (error == null || error.code != 400 && error.code != 403 || TextUtils.isEmpty(error.text)) {
            return false;
        }
        final TLRPC.TL_documentAttributeVideo a = shaped(uploaded(request));
        if (a == null || a.w != a.h) {
            return false;
        }
        for (String other : new String[]{"ALLOW_PAYMENT_REQUIRED", "CHAT_", "USER_", "PEER_", "CHANNEL_", "YOU_BLOCKED_USER", "FILE_REFERENCE_",
            "SCHEDULE_", "BALANCE_TOO_LOW", "TOPIC_", "REPLY_", "INPUT_USER_DEACTIVATED", "VOICE_MESSAGES_FORBIDDEN",
            "PRIVACY_", "QUOTE_", "STORY_", "EFFECT_", "FILE_PART", "SEND_AS_", "PAYMENT_"}) {
            if (error.text.startsWith(other)) {
                return false;
            }
        }
        return true;
    }

    /** Takes the shape off the request and the message in the chat; the same round goes again. */
    public static void takeOff(TLObject request, TLRPC.Message message) {
        final TLRPC.TL_documentAttributeVideo a = shaped(uploaded(request));
        if (a != null) {
            a.display_metadata = null;
        }
        final TLRPC.TL_documentAttributeVideo b = shaped(sent(message));
        if (b != null) {
            b.display_metadata = null;
        }
        if (message != null) {
            plainAgain.add(message.random_id);
        }
    }

    /** The server took a round; {@code answer} is the message as it keeps it. */
    public static void onSent(int account, boolean shaped, long randomId, TLRPC.Message answer) {
        if (shaped) {
            if (shaped(sent(answer)) != null) {
                if (state(account) != ACCEPTED) {
                    setState(account, ACCEPTED);
                }
            } else if (isRound(sent(answer))) { // (an answer without the video says nothing about the shape)
                refused(account);
            }
        } else if (plainAgain.remove(randomId)) {
            refused(account);
        }
    }

    /** The round did not go without its shape either: the shape was not the reason. */
    public static void onFailed(long randomId) {
        plainAgain.remove(randomId);
    }

    private static void refused(int account) {
        setState(account, REFUSED);
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.showBulletin,
            Bulletin.TYPE_ERROR, LocaleController.getString(R.string.SG_RoundShapeRefused)));
    }

    // endregion
}
