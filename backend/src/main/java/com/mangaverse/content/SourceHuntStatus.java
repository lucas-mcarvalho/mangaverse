package com.mangaverse.content;

/** Situação de uma caçada de fontes. */
public enum SourceHuntStatus {
    PENDING, RUNNING, DONE, CANCELLED, FAILED;

    public boolean active() {
        return this == PENDING || this == RUNNING;
    }
}
