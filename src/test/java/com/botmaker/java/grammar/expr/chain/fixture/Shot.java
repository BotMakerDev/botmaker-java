// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr.chain.fixture;

import java.util.Objects;

/** A picture-like class a bot builds by its public constructor, then links: {@code new Shot("a.png").frames(3)}. */
public final class Shot {

    private final String path;
    private final int frames;

    public Shot(String path) {
        this(path, 1);
    }

    private Shot(String path, int frames) {
        if (path.isBlank()) throw new IllegalArgumentException("no path");
        this.path = path;
        this.frames = frames;
    }

    public Shot frames(int count) {
        return new Shot(path, count);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Shot shot && shot.path.equals(path) && shot.frames == frames;
    }

    @Override
    public int hashCode() {
        return Objects.hash(path, frames);
    }
}
