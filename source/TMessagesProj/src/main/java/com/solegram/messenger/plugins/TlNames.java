package com.solegram.messenger.plugins;

/**
 * Telegram 13.5 generates its TL classes (org.telegram.tlgen: TLMethod_messages_sendMessage, TLGen_Update_updateNewMessage);
 * plugins, their hooks and our own rules know them by the names used before (TL_messages_sendMessage,
 * TL_updateNewMessage). Pure Java.
 */
final class TlNames {

    /** Names that changed with the generated classes: the old ones stood in another namespace ("old>new", no "TL_"). */
    private static final String MOVED =
        "account_Tl_getUniqueGiftChatThemes>account_getUniqueGiftChatThemes "
        + "account_finishPasskeyLogin>auth_finishPasskeyLogin account_getBirthdays>contacts_getBirthdays "
        + "account_getRequirementsToContact>users_getRequirementsToContact "
        + "account_getSavedMusicByID>users_getSavedMusicByID account_getWebPagePreview>messages_getWebPagePreview "
        + "account_initPasskeyLogin>auth_initPasskeyLogin account_updateSimBindState>updateSimBindState "
        + "changeStarsSubscription>payments_changeStarsSubscription checkPaidAuth>auth_checkPaidAuth "
        + "createAlbum>stories_createAlbum deleteAlbum>stories_deleteAlbum "
        + "deleteAllWelcomeMessages>ephemeral_deleteAllWelcomeMessages deleteFactCheck>messages_deleteFactCheck "
        + "deleteMessage>ephemeral_deleteMessage deleteWelcomeMessage>ephemeral_deleteWelcomeMessage "
        + "editCloseFriends>contacts_editCloseFriends editFactCheck>messages_editFactCheck "
        + "fulfillStarsSubscription>payments_fulfillStarsSubscription getAlbums>stories_getAlbums "
        + "getBroadcastStats>stats_getBroadcastStats getCallbackAnswer>ephemeral_getCallbackAnswer "
        + "getCollectibleInfo>fragment_getCollectibleInfo getFactCheck>messages_getFactCheck "
        + "getMegagroupStats>stats_getMegagroupStats getMessagePublicForwards>stats_getMessagePublicForwards "
        + "getMessageStats>stats_getMessageStats getSavedMusic>users_getSavedMusic "
        + "getStarGiftActiveAuctions>payments_getStarGiftActiveAuctions "
        + "getStarGiftAuctionAcquiredGifts>payments_getStarGiftAuctionAcquiredGifts "
        + "getStarGiftAuctionState>payments_getStarGiftAuctionState getStarsSubscriptions>payments_getStarsSubscriptions "
        + "getStoryPublicForwards>stats_getStoryPublicForwards getStoryReactionsList>stories_getStoryReactionsList "
        + "getWelcomeMessages>ephemeral_getWelcomeMessages iv_getRichMessage>messages_getRichMessage "
        + "loadAsyncGraph>stats_loadAsyncGraph reorderAlbums>stories_reorderAlbums reportMessage>ephemeral_reportMessage "
        + "reportMessagesDelivery>messages_reportMessagesDelivery resolveStarGiftOffer>payments_resolveStarGiftOffer "
        + "sendStarGiftOffer>payments_sendStarGiftOffer "
        + "stars_acceptStarGiftOnchainOffer>payments_acceptStarGiftOnchainOffer "
        + "stars_buyStarGiftOnchain>payments_buyStarGiftOnchain "
        + "stars_cancelStarGiftOnchainOffer>payments_cancelStarGiftOnchainOffer "
        + "stars_cancelStarGiftOnchainSale>payments_cancelStarGiftOnchainSale "
        + "stars_checkCanSendGift>payments_checkCanSendGift stars_convertStarGift>payments_convertStarGift "
        + "stars_craftStarGift>payments_craftStarGift stars_createStarGiftCollection>payments_createStarGiftCollection "
        + "stars_declineStarGiftOnchainOffer>payments_declineStarGiftOnchainOffer "
        + "stars_deleteStarGift>payments_deleteStarGift stars_deleteStarGiftCollection>payments_deleteStarGiftCollection "
        + "stars_depositStarGift>payments_depositStarGift stars_displayStarGift>payments_displayStarGift "
        + "stars_getCraftStarGifts>payments_getCraftStarGifts stars_getResaleStarGifts>payments_getResaleStarGifts "
        + "stars_getResaleStarGiftsMerged>payments_getResaleStarGiftsMerged "
        + "stars_getSavedStarGift>payments_getSavedStarGift stars_getSavedStarGifts>payments_getSavedStarGifts "
        + "stars_getStarGiftCollections>payments_getStarGiftCollections "
        + "stars_getStarGiftUpgradeAttributes>payments_getStarGiftUpgradeAttributes "
        + "stars_getStarGiftUpgradePreview>payments_getStarGiftUpgradePreview "
        + "stars_getStarGiftWithdrawalUrl>payments_getStarGiftWithdrawalUrl stars_getStarGifts>payments_getStarGifts "
        + "stars_getUniqueStarGift>payments_getUniqueStarGift "
        + "stars_getUniqueStarGiftValueInfo>payments_getUniqueStarGiftValueInfo "
        + "stars_reorderStarGiftCollections>payments_reorderStarGiftCollections stars_saveStarGift>payments_saveStarGift "
        + "stars_sendStarGiftOnchainOffer>payments_sendStarGiftOnchainOffer "
        + "stars_toggleChatStarGiftNotifications>payments_toggleChatStarGiftNotifications "
        + "stars_toggleStarGiftsPinnedToTop>payments_toggleStarGiftsPinnedToTop "
        + "stars_transferStarGift>payments_transferStarGift stars_updatePaidMessagesPrice>channels_updatePaidMessagesPrice "
        + "stars_updateStarGiftCollection>payments_updateStarGiftCollection "
        + "stars_updateStarGiftOnchainPrice>payments_updateStarGiftOnchainPrice "
        + "stars_updateStarGiftPrice>payments_updateStarGiftPrice stars_upgradeStarGift>payments_upgradeStarGift "
        + "stars_withdrawStarGift>payments_withdrawStarGift startLive>stories_startLive "
        + "statsGetPollStats>stats_getPollStats togglePinnedToTop>stories_togglePinnedToTop "
        + "toncenter_createOnrampSession>payments_createOnrampSession "
        + "toncenter_getOnrampAvailability>payments_getOnrampAvailability "
        + "toncenter_getOnrampBaseCurrencies>payments_getOnrampBaseCurrencies "
        + "toncenter_getOnrampLimits>payments_getOnrampLimits toncenter_getOnrampProviders>payments_getOnrampProviders "
        + "toncenter_getOnrampQuote>payments_getOnrampQuote updateAlbum>stories_updateAlbum "
        + "updateContactNote>contacts_updateContactNote wallet_getCurrencyRates>payments_getCurrencyRates "
        + "wallet_tonConnectGetNextEventId>wallet_tonConnectNextEventId";
    private static final java.util.Map<String, String> TO_NEW = new java.util.HashMap<>();
    private static final java.util.Map<String, String> TO_OLD = new java.util.HashMap<>();
    static {
        for (String pair : MOVED.split(" ")) {
            final int at = pair.indexOf('>');
            final String before = "TL_" + pair.substring(0, at), now = "TL_" + pair.substring(at + 1);
            TO_NEW.put(before, now);
            if (!TO_OLD.containsKey(now)) {
                TO_OLD.put(now, before);
            }
        }
    }

    private TlNames() {
    }

    /** The name requests and updates have now, whatever way a plugin names them (a generated class, an old name). */
    static String current(String name) {
        final String canonical = canonical(name);
        final String now = TO_NEW.get(canonical);
        return now != null ? now : canonical;
    }

    /** What {@code name} was called before the generated classes, when that differs; else null. */
    static String old(String name) {
        return TO_OLD.get(name);
    }

    /** The name plugins know for a generated class's name; any other name as it is. */
    static String canonical(String simple) {
        if (simple == null) {
            return null;
        }
        if (simple.startsWith("TLMethod_")) {
            return "TL_" + withoutLayer(simple.substring(9));
        }
        if (simple.startsWith("TLGen_")) {
            return constructor(simple.substring(6));
        }
        return simple;
    }

    /** "Update_updateNewMessage" → "TL_updateNewMessage", "messages_Messages_messagesSlice" → "TL_messages_messagesSlice". */
    private static String constructor(String rest) {
        int typeStart = 0;
        String namespace = "";
        if (!rest.isEmpty() && !Character.isUpperCase(rest.charAt(0))) {
            final int u = rest.indexOf('_');
            if (u < 0) {
                return "TL_" + rest;
            }
            namespace = rest.substring(0, u + 1);
            typeStart = u + 1;
        }
        final int u = rest.indexOf('_', typeStart);
        // the only constructor of its type has the type's name: TLGen_help_InviteText is TL_help_inviteText
        final String own = u >= 0 ? withoutLayer(rest.substring(u + 1))
            : rest.length() > typeStart ? Character.toLowerCase(rest.charAt(typeStart)) + rest.substring(typeStart + 1) : "";
        return "TL_" + namespace + own;
    }

    private static String withoutLayer(String s) {
        final int at = s.lastIndexOf("_layer");
        if (at <= 0 || at + 6 >= s.length()) {
            return s;
        }
        for (int i = at + 6; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return s;
            }
        }
        return s.substring(0, at);
    }
}
