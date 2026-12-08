# SeLang chapter tests

All 66 supplied programs are grouped into exactly ten `.lox` files, one per
chapter from 4 through 13. The precedence test spans Chapters 5–6 and lives in
Chapter 5. The four integration programs live in Chapter 13.

The initial run and its diagnostic differences are recorded in [RESULTS.md](RESULTS.md).

Run from the repository root with Python 3.10+ and a JDK on your PATH:

```sh
python3 tests/run_tests.py
python3 tests/run_tests.py --chapter 13
python3 tests/run_tests.py --test 40
python3 tests/run_tests.py --json /tmp/selang-test-results.json
```

The runner compiles the current `jlox/src` Java sources into a temporary directory.
It starts a fresh interpreter process for each test and deletes temporary files
afterward. It does not need the `selang` alias or change the existing `out` folder.

Each chapter file is a collection of independent programs, separated by
`// test:` markers. Use the runner rather than passing an entire chapter file to
`selang`: intentional syntax errors and repeated declarations require isolation.
To run a case manually, copy only that case's program into a separate `.lox` file.

Expectations are stored next to the programs:

```lox
// test: 03_arithmetic
// exit: 0
// expect: 15

print 10 + 5;
```

`// expect:` lines specify exact stdout lines. `// error:` lines specify each
expected diagnostic in order. Error locations and leading/trailing diagnostic
whitespace are ignored; wording, punctuation, and internal whitespace are checked.
Negative tests expect empty stdout, including the parser recovery case, which
also requires exactly two diagnostics. The elapsed time from `clock()` must be a
finite, nonnegative number rather than a fixed value.

The runner reports strict passes separately from cases matching stdout, exit code,
and diagnostic count. This makes error-message differences visible without
mistaking them for successful strict checks. Exit status is `0` when all selected
tests pass, `1` for test failures, and `2` for runner or compilation errors. Each
case has a ten-second timeout.
