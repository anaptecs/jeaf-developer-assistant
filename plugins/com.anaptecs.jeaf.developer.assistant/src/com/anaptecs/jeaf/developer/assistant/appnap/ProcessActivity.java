package com.anaptecs.jeaf.developer.assistant.appnap;

import com.sun.jna.Function;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;

/**
 * Access to the activity API of <code>NSProcessInfo</code>.
 */
final class ProcessActivity {
  /**
   * NSActivityUserInitiatedAllowingIdleSystemSleep: no App Nap, but the Mac can still go to sleep when idle.
   */
  private static final long USER_INITIATED_ALLOWING_IDLE_SYSTEM_SLEEP = 0x00EFFFFFL;

  private static final NativeLibrary OBJC = NativeLibrary.getInstance("objc");

  private static final Function MSG_SEND = OBJC.getFunction("objc_msgSend");

  private ProcessActivity( ) {
  }

  /**
   * Begins an activity that lasts until it is ended or the process ends.
   *
   * @param reason Reason for the activity, used by macOS for debugging purposes.
   * @return Token of the activity.
   */
  static Pointer begin( String reason ) {
    // Not loaded by default in every process
    NativeLibrary.getInstance("Foundation");

    Pointer processInfo = send(getClass("NSProcessInfo"), "processInfo");
    Pointer reasonString = send(send(getClass("NSString"), "alloc"), "initWithUTF8String:", reason);
    Pointer activity = send(processInfo, "beginActivityWithOptions:reason:", USER_INITIATED_ALLOWING_IDLE_SYSTEM_SLEEP,
        reasonString);
    send(reasonString, "release");
    if (activity == null) {
      throw new IllegalStateException("macOS did not return an activity.");
    }
    // macOS ends the activity as soon as its token is deallocated
    return send(activity, "retain");
  }

  /**
   * @param activity Token returned by {@link #begin(String)}.
   */
  static void end( Pointer activity ) {
    send(send(getClass("NSProcessInfo"), "processInfo"), "endActivity:", activity);
    send(activity, "release");
  }

  private static Pointer getClass( String name ) {
    return OBJC.getFunction("objc_getClass").invokePointer(new Object[] { name });
  }

  private static Pointer send( Pointer receiver, String selector, Object... arguments ) {
    Object[] allArguments = new Object[arguments.length + 2];
    allArguments[0] = receiver;
    allArguments[1] = OBJC.getFunction("sel_registerName").invokePointer(new Object[] { selector });
    System.arraycopy(arguments, 0, allArguments, 2, arguments.length);
    return MSG_SEND.invokePointer(allArguments);
  }
}
