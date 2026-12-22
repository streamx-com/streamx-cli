package com.streamx.cli.platform;

import java.util.Collections;
import java.util.Iterator;

public class ClusterIdCompletionCandidates implements Iterable<String> {
  /** Clusters available to an existing project. */
  public static class Project extends ClusterIdCompletionCandidates {
  }

  /** Clusters enabled in the staged configuration, including unavailable clusters. */
  public static class Staged extends ClusterIdCompletionCandidates {
  }

  @Override
  public Iterator<String> iterator() {
    return Collections.emptyIterator();
  }
}
