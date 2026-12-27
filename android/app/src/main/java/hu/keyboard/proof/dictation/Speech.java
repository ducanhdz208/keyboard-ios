// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

/** Something that listens and writes: the online model, or the phone's recognizer. */
public interface Speech {
  boolean active();

  /** Ends dictation; what was said last still arrives. */
  void stop();

  /** Ends dictation at once and says nothing more. */
  void cancel();
}
