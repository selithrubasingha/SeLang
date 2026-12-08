# SeLang test results

Run on 2026-12-08 using `python3 tests/run_tests.py` against the current interpreter.
All 18 Java source files compiled successfully.

**Strict result: 61/66 passed, 5 failed.** All 40 feature tests and all four
integration programs passed. All 22 invalid programs produced no stdout and
returned the expected exit code, but five differed from the diagnostic expectations.
No interpreter source files were changed for this test run.

| Chapter | Coverage | Passed | Total |
| --- | --- | ---: | ---: |
| 4 | Scanning | 2 | 3 |
| 5 | Expressions and precedence | 1 | 1 |
| 6 | Parsing and recovery | 2 | 2 |
| 7 | Evaluation and operand errors | 6 | 6 |
| 8 | Variables, environments, and assignment | 5 | 5 |
| 9 | Control flow | 5 | 5 |
| 10 | Functions, recursion, closures, and native functions | 10 | 10 |
| 11 | Resolving and binding | 6 | 6 |
| 12 | Classes and instances | 10 | 11 |
| 13 | Inheritance and integration programs | 14 | 17 |
| **Total** | | **61** | **66** |

## Diagnostic differences

| Test | Expected diagnostic | Actual diagnostic | Exit code |
| --- | --- | --- | ---: |
| 42: unterminated string | `Unterminated string.` | `Unterminated string.` followed by `Expect expression.` | 65 |
| 57: primitive property | `Only instances have properties.` | `Only instances have properties` | 70 |
| 59: invalid superclass | `Superclass must be a class.` | `Superclass must be a class` | 70 |
| 60: super outside class | `Can't use 'super' outside of a class.` | `Can't use 'super' outside of a class .` | 65 |
| 62: missing super method | `Undefined property 'missing'.` | `Undefined propertymissing'.` | 70 |

Test 42 correctly rejects the unterminated string. The extra message occurs because
the parser still runs after the scanner reports the error, then sees a `print`
statement without an expression. This is a cascading diagnostic, rather than an
accepted invalid program. The fixture's strict expectation permits only the supplied
string diagnostic, so it fails the diagnostic-count check.

The remaining four failures concern error-message formatting. Their stdout, exit
codes, and diagnostic counts all match. Leading and trailing diagnostic whitespace
and line locations are excluded from comparisons; punctuation and internal spaces
remain significant.

The parser recovery test passed: both syntax errors were reported and neither
`100` nor `200` was printed. The prime generator, linked list, bank account, and
binary search tree programs all produced their expected output. Inheritance,
lexical `super`, receiver binding, and closures capturing `this` and `super` passed.

## Rerunning

```sh
python3 tests/run_tests.py
python3 tests/run_tests.py --chapter 13
python3 tests/run_tests.py --test 42
```

The full suite currently exits with status `1` because diagnostic mismatches count
as strict failures. Expected interpreter errors are successful tests when their
output, diagnostic, and exit code match the fixture.
