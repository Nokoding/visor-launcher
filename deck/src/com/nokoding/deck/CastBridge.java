package com.nokoding.deck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 2.46: what the casting process says to Deck's main process: the AirPlay code, that it is over, that a
 * mirror wants its screen, that its picture moved (2.48), and who is connected (CastState). Declared in the manifest (not exported, private build only), so it arrives even when
 * neither Deck's home nor the PS menu service is running. The sender names this class, so nothing outside the
 * package can hear a code.
 */
public final class CastBridge extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String what = i.getStringExtra(AirControl.X_WHAT);
        if (AirControl.WHAT_CODE.equals(what)) {
            CodeBoard.received(c, i.getStringExtra(AirControl.X_DIGITS), i.getStringExtra(AirControl.X_WHO),
                    i.getIntExtra(AirControl.X_SERIAL, 0), i.getLongExtra(AirControl.X_LEFT, 0));
        } else if (AirControl.WHAT_CODE_DONE.equals(what)) {
            CodeBoard.ended(i.getIntExtra(AirControl.X_SERIAL, 0));
        } else if (AirControl.WHAT_MUSIC.equals(what)) {
            // 2.49: AirPlay sound, for the music screen
            MusicHub.get(c).airplay(i.getBooleanExtra(AirControl.X_ON, false), i.getStringExtra(AirControl.X_WHO),
                    i.getStringExtra(AirControl.X_TITLE), i.getStringExtra(AirControl.X_ARTIST), i.getStringExtra(AirControl.X_ALBUM),
                    i.getByteArrayExtra(AirControl.X_COVER), i.getIntExtra(AirControl.X_STAMP, 0),
                    i.getLongExtra(AirControl.X_POS, 0), i.getLongExtra(AirControl.X_DUR, 0), i.getBooleanExtra(AirControl.X_PLAYING, false));
        } else if (AirControl.WHAT_MOTION.equals(what)) {
            // 2.48: the mirrored picture moved: the idle clock starts again, and a dimmed screen comes back
            DimHub dim = DimHub.peek();
            if (dim != null) dim.motion();
        } else if (AirControl.WHAT_CAST.equals(what)) {
            CastState.NOW.take(i.getBooleanExtra(AirControl.X_MIRA, false), i.getBooleanExtra(AirControl.X_ON, false),
                    i.getStringExtra(AirControl.X_WHO), i.getIntExtra(AirControl.X_W, 0), i.getIntExtra(AirControl.X_H, 0),
                    i.getBooleanExtra(AirControl.X_FRONT, false), i.getBooleanExtra(AirControl.X_BOTH, false));
        } else if (AirControl.WHAT_OPEN.equals(what)) {
            // 2.49: a cast picture comes before the music screen
            PsService ps = PsService.live;
            if (ps != null) ps.musicAway();
            // 2.47: without the service, the control center is drawn in Deck's window: the picture waits for it to close
            HomeActivity front = HomeActivity.front;
            if (PsService.live == null && front != null && front.holdMirror()) {
                AirControl.event(c, AirControl.EVENT_HOLD, null);
                return;
            }
            // the PS menu service may start a screen from the background; without it, only Deck in front can
            Context from = PsService.live != null ? PsService.live : c;
            try {
                from.startActivity(new Intent().setClassName(c, AirControl.ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable t) {
                android.util.Log.w("DeckCast", "could not open the screen: " + t.getClass().getSimpleName());
            }
        }
    }
}
