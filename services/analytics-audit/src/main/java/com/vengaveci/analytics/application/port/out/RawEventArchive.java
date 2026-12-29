package com.vengaveci.analytics.application.port.out;

import com.vengaveci.analytics.domain.ReceivedEvent;

/** Raw copy of every event for Athena (Sprint 4, S4-06). Writing the same event twice leaves one copy. */
public interface RawEventArchive {

	void archive(ReceivedEvent event);
}
