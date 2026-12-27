package com.algebra.lusql.ui;

import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import java.util.List;
import java.util.Objects;

final class EngineBackend implements ConsoleBackend {

    private final Engine engine;

    EngineBackend(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    @Override
    public String runScript(String sql) {
        return ScriptRunner.runScript(engine, sql);
    }

    @Override
    public List<ScriptRunner.Outcome> outcomes(String sql) {
        return ScriptRunner.outcomes(engine, sql);
    }
}
