package com.pulseloyalty.core.account;

public enum EntryType {
  /** Points from a purchase. */
  EARN,
  /** Points from a promotion. */
  BONUS,
  /** Points spent on a reward; always negative. */
  BURN
}
