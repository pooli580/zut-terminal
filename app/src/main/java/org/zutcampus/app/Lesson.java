package org.zutcampus.app;

import java.time.LocalDateTime;
import java.time.ZoneId;

record Lesson(String title, String room, LocalDateTime starts, LocalDateTime ends, Source source) {
    static final ZoneId CAMPUS_ZONE = ZoneId.of("Asia/Shanghai");
    enum Source { MANUAL, ICS, PORTAL }

    boolean imported() {
        return source != Source.MANUAL;
    }
}
