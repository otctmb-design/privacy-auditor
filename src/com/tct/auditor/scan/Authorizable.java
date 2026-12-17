package com.tct.auditor.scan;

import android.content.Context;

/** A check that waits for you to confirm the network is yours before it does anything active (capability 31). */
public interface Authorizable {
    /** The plain-English reminder shown before you confirm. */
    String reminder(Context c);

    /** Records your answer for the current network. */
    void authorize(Context c, boolean yes);
}
