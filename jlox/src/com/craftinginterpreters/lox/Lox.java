package com.craftinginterpreters.lox;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public class Lox {
    private static final Interpreter interpreter = new Interpreter();
    static boolean hadError = false;
    static boolean hadRuntimeError = false;

    public static void main(String[] args) throws IOException {
        if (args.length > 1) {
            System.out.println("Usage: jlox [script]");
            System.exit(64);
        } else if (args.length == 1) {
            runFile(args[0]);
        } else {
            runPrompt();
        }
    }

    // If we give a path to a file, this method reads and runs that file.
    private static void runFile(String path) throws IOException {
        byte[] bytes = Files.readAllBytes(Paths.get(path));
        run(new String(bytes, Charset.defaultCharset()));

        // Indicate the error in the exit code.
        if (hadError) System.exit(65);
        if (hadRuntimeError) System.exit(70);
    }

    // If no arguments are given, this method runs one line at a time.
    private static void runPrompt() throws IOException {
        InputStreamReader input = new InputStreamReader(System.in);
        BufferedReader reader = new BufferedReader(input);

        // similar to
        // while (true) {
        //    repeat forever
        // }
        for (;;) {
            System.out.print("> ");
            String line = reader.readLine();
            if (line == null) {
                break;
            }
            run(line);

            hadError = false;
        }
    }

    // Scans, parses, resolves local names, then interprets a source program.
    private static void run(String source) {
       List<Token> tokens = new Scanner(source).scanTokens();

       // Stop before parsing an incomplete token stream after a scanner error.
       if (hadError) return;

       Parser parser = new Parser(tokens);
       List<Stmt> statements = parser.parse();

        // Syntax errors prevent resolution and execution of an invalid tree.
        if (hadError) return ;

        // Record lexical distances before runtime lookups use them.
        Resolver resolver = new Resolver(interpreter);
        resolver.resolve(statements);

        // Resolver errors make the syntax tree unsafe to execute.
        if (hadError) return;

        interpreter.interpret(statements);

    }

    static void error(int line, String message) {
        report(line, "", message);
    }

    static void error(Token token, String message) {
        if (token.type == TokenType.EOF){
            report(token.line, " at end", message);
        } else {
            report(token.line, " at '" + token.lexeme + "'", message);
        }
    }

    static void runtimeError(RuntimeError error) {
        System.err.println(error.getMessage() + "\n[line " + error.token.line + "]");
        hadRuntimeError = true;
    }

    // Reports an error with the given line and location.
    private static void report(int line, String where,
                               String message) {
        System.err.println(
                "[line " + line + "] Error" + where + ": " + message);
        hadError = true;
    }
}
