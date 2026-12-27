package com.algebra.lusql.ui;

import com.algebra.lusql.cli.ScriptRunner;
import java.util.List;

/** Ono što web konzola treba od enginea. Implementacije ne moraju biti thread-safe. */
interface ConsoleBackend {

    String runScript(String sql);

    List<ScriptRunner.Outcome> outcomes(String sql);
}
