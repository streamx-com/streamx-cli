package com.streamx.cli.platform;

/** A saved DNS verification result or a live domain status including TLS. */
public sealed interface DomainView permits ProjectDomainView, DomainStatusView {
  String id();

  String domain();
}
