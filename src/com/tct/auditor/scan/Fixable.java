package com.tct.auditor.scan;

import android.content.Context;
import android.content.Intent;

/** A check whose TURNED_OFF gate can be fixed by opening a system settings screen. */
public interface Fixable {
    String fixLabel();
    Intent fixIntent(Context c);
}
