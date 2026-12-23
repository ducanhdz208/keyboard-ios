// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

/** Something that listens and writes: the online model, or the phone's recognizer. */
interface Speech {
  boolean active();

  /** Ends dictation; what was said last still arrives. */
  void stop();

  /** Ends dictation at once and says nothing more. */
  void cancel();
}
