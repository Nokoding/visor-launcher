package com.nokoding.deck;

import java.util.Locale;

/**
 * 2.40: which Steam Deck sound plays for which Deck event, for packs in the DeckThemes AudioLoader format
 * (github.com/DeckThemes/SDH-AudioLoader). Each event lists the Steam file names that may fill it, best first. A Steam name
 * that is not here is ignored, and an event with none of its names in a pack keeps Deck's own sound. Pure Java.
 */
final class SteamSounds {
    private SteamSounds() {}

    /** By SoundMap event index. */
    static final String[][] NAMES = new String[SoundMap.EVENTS.length][];

    private static void of(int ev, String... names) { NAMES[ev] = names; }

    static {
        of(SoundMap.MOVE, "deck_ui_navigation.wav", "deck_ui_misc_10.wav");
        of(SoundMap.WHEEL_TICK, "deck_ui_tile_scroll.wav", "deck_ui_navigation.wav");
        of(SoundMap.SELECT, "deck_ui_default_activation.wav");
        of(SoundMap.BACK, "deck_ui_out_of_game_detail.wav", "deck_ui_hide_modal.wav");
        of(SoundMap.MENU_OPEN, "deck_ui_show_modal.wav");
        of(SoundMap.MENU_CLOSE, "deck_ui_hide_modal.wav");
        of(SoundMap.LOCK_ON);
        of(SoundMap.LAUNCH, "deck_ui_launch_game.wav", "deck_ui_into_game_detail.wav");
        of(SoundMap.ERROR, "confirmation_negative.wav", "deck_ui_bumper_end_02.wav", "bumper_end.wav");
        of(SoundMap.MODE_GAMEPAD);
        of(SoundMap.MODE_REMOTE);
        of(SoundMap.TOGGLE, "deck_ui_switch_toggle_on.wav", "deck_ui_switch_toggle_off.wav", "deck_ui_tab_transition_01.wav");
        of(SoundMap.PACK_LOADED, "confirmation_positive.wav");
        of(SoundMap.TEST_COMPLETE, "deck_ui_achievement_toast.wav", "confirmation_positive.wav");
        of(SoundMap.TYPE_TICK, "deck_ui_typing.wav");
        of(SoundMap.FLYOUT_OPEN, "deck_ui_side_menu_fly_in.wav", "deck_ui_show_modal.wav");
        of(SoundMap.FLYOUT_CLOSE, "deck_ui_side_menu_fly_out.wav", "deck_ui_hide_modal.wav");
        of(SoundMap.NOTE, "deck_ui_message_toast.wav", "deck_ui_toast.wav", "ui_steam_message_old_smooth.m4a",
                "steam_chatroom_notification.m4a", "steam_at_mention.m4a", "pop_sound.wav");
        of(SoundMap.LISTEN_START);
        of(SoundMap.LISTEN_STOP);
        of(SoundMap.SLIDER_UP, "deck_ui_slider_up.wav", "deck_ui_volume.wav", "deck_ui_switch_toggle_on.wav");
        of(SoundMap.SLIDER_DOWN, "deck_ui_slider_down.wav", "deck_ui_volume.wav", "deck_ui_switch_toggle_off.wav");
    }

    /** The name without its audio ending, lower case, so deck_ui_toast.ogg stands in for deck_ui_toast.wav. */
    static String stem(String name) {
        String l = name.toLowerCase(Locale.ROOT);
        for (String e : SoundMap.EXTS) if (l.endsWith(e)) return l.substring(0, l.length() - e.length());
        return l;
    }
}
