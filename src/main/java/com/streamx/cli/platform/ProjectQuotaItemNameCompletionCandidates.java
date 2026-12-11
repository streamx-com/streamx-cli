package com.streamx.cli.platform;

import java.util.Collections;
import java.util.Iterator;

/**
 * Marker for dynamic quota-item-name completion. The zsh completion script resolves the values
 * at TAB time via the hidden {@code __complete-quota-item-names <orgId> <projectId>}
 * command, passing the organization ID and project ID already typed on the command line.
 */
public class ProjectQuotaItemNameCompletionCandidates implements Iterable<String> {
  @Override
  public Iterator<String> iterator() {
    return Collections.emptyIterator();
  }
}
