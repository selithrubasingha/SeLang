#!/usr/bin/env python3
"""Compile jlox and run independent cases from the chapter .lox collections."""

import argparse
from collections import Counter
from dataclasses import dataclass, field
import json
import math
from pathlib import Path
import re
import subprocess
import sys
import tempfile


TESTS = Path(__file__).resolve().parent
ROOT = TESTS.parent
MAIN = 'com.craftinginterpreters.lox.Lox'
NUMBER = '<nonnegative number>'


@dataclass
class Case:
    chapter: int
    name: str
    source: list[str] = field(default_factory=list)
    output: list[str] = field(default_factory=list)
    errors: list[str] = field(default_factory=list)
    exit_code: int | None = None


def load_cases():
    cases = []
    for path in sorted(TESTS.glob('chapter_*.lox')):
        chapter = int(path.stem.split('_')[1])
        current = None
        for line in path.read_text(encoding='utf-8').splitlines():
            if line.startswith('// test: '):
                current = Case(chapter, line.removeprefix('// test: '))
                cases.append(current)
            elif current is not None:
                if line.startswith('// expect: '):
                    current.output.append(line.removeprefix('// expect: '))
                elif line.startswith('// error: '):
                    current.errors.append(line.removeprefix('// error: '))
                elif line.startswith('// exit: '):
                    current.exit_code = int(line.removeprefix('// exit: '))
                else:
                    current.source.append(line)
    ids = [int(case.name.split('_')[0]) for case in cases]
    if sorted(ids) != list(range(1, 67)):
        raise ValueError('Expected exactly one copy of every test numbered 01 through 66.')
    for case in cases:
        if case.exit_code not in (0, 65, 70) or not any(case.source):
            raise ValueError(f'{case.name}: missing source or valid exit expectation')
        if bool(case.errors) != (case.exit_code != 0):
            raise ValueError(f'{case.name}: error expectation and exit code disagree')
    return cases


def output_matches(expected, actual):
    if len(expected) != len(actual):
        return False
    for wanted, got in zip(expected, actual):
        if wanted == NUMBER:
            try:
                value = float(got)
            except ValueError:
                return False
            if not math.isfinite(value) or value < 0:
                return False
        elif wanted != got:
            return False
    return True


def error_messages(stderr):
    # Compare messages without line locations; retain punctuation and internal spaces.
    # Runtime errors print their location on a separate line.
    messages = []
    for line in stderr.splitlines():
        if re.fullmatch(r'\[line \d+\]', line):
            continue
        line = re.sub(r"^\[line \d+\] Error(?: at (?:'.*?'|end))?:\s*", '', line)
        if line.strip():
            messages.append(line.strip())
    return messages


def run_case(case, classes, directory):
    script = directory / f'{case.name}.lox'
    script.write_text('\n'.join(case.source) + '\n', encoding='utf-8')
    try:
        # Each process gets fresh globals and error flags, including for negative tests.
        process = subprocess.run(
            ['java', '-cp', str(classes), MAIN, str(script)],
            cwd=ROOT, capture_output=True, text=True, encoding='utf-8', timeout=10,
        )
    except subprocess.TimeoutExpired:
        return {'chapter': case.chapter, 'name': case.name, 'passed': False,
                'behavior_passed': False, 'problems': ['execution exceeded 10 seconds']}
    output = process.stdout.splitlines()
    errors = error_messages(process.stderr)
    problems = []
    if process.returncode != case.exit_code:
        problems.append(f'exit: expected {case.exit_code}, got {process.returncode}')
    if not output_matches(case.output, output):
        problems.append(f'stdout: expected {case.output!r}, got {output!r}')
    behavior_passed = not problems
    # A diagnostic mismatch fails the strict check even if execution was correct.
    if errors != case.errors:
        problems.append(f'errors: expected {case.errors!r}, got {errors!r}')
    if len(errors) != len(case.errors):
        behavior_passed = False
    return {'chapter': case.chapter, 'name': case.name, 'passed': not problems,
            'behavior_passed': behavior_passed, 'problems': problems,
            'exit_code': process.returncode, 'stdout': process.stdout,
            'stderr': process.stderr}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--chapter', type=int, choices=range(4, 14))
    parser.add_argument('--test', type=int, choices=range(1, 67))
    parser.add_argument('--json', type=Path, help='also write a detailed JSON report')
    args = parser.parse_args()
    cases = [case for case in load_cases()
             if (args.chapter is None or case.chapter == args.chapter)
             and (args.test is None or int(case.name.split('_')[0]) == args.test)]
    if not cases:
        parser.error('No test matches both filters.')

    with tempfile.TemporaryDirectory(prefix='selang-tests-') as temporary:
        directory = Path(temporary)
        classes = directory / 'classes'
        sources = sorted((ROOT / 'jlox' / 'src').rglob('*.java'))
        subprocess.run(['javac', '-d', str(classes), *map(str, sources)],
                       cwd=ROOT, check=True, timeout=60)
        print(f'Compiled {len(sources)} Java source files. Running {len(cases)} tests.')
        results = []
        for case in cases:
            result = run_case(case, classes, directory)
            results.append(result)
            status = 'PASS' if result['passed'] else 'FAIL'
            print(f'{status} chapter {case.chapter:02}: {case.name}')
            for problem in result['problems']:
                print(f'  {problem}')

    totals = Counter(result['chapter'] for result in results)
    passed = Counter(result['chapter'] for result in results if result['passed'])
    print()
    for chapter in sorted(totals):
        print(f'Chapter {chapter:02}: {passed[chapter]}/{totals[chapter]} passed')
    count = sum(result['passed'] for result in results)
    behavior = sum(result['behavior_passed'] for result in results)
    print(f'\nStrict result: {count}/{len(results)} passed; {len(results) - count} failed.')
    print(f'Output, exit code, and diagnostic count: {behavior}/{len(results)} passed.')
    if args.json:
        args.json.write_text(json.dumps({'passed': count, 'total': len(results),
                                        'behavior_passed': behavior, 'results': results},
                                       indent=2) + '\n', encoding='utf-8')
    return 0 if count == len(results) else 1


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        print(f'Test runner error: {error}', file=sys.stderr)
        sys.exit(2)
