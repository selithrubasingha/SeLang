package com.craftinginterpreters.tool;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.List;

public class GenerateAst {

    // Generates expression and statement AST classes in the requested directory.
    public static void main(String[] args) throws IOException {

        if (args.length != 1) {
            System.err.println("Usage: generate_ast <output directory>");
            System.exit(64);
        }

        String outputDir = args[0];

        // Adds assignment and variable reference nodes to the expression tree.
        defineAst(outputDir, "Expr", Arrays.asList(
                "Assign   : Token name, Expr value",
                "Binary   : Expr left, Token operator, Expr right",
                "Call      : Expr callee , Token paren , List<Expr> arguments",
                // Property reads and writes keep the receiver expression and property name.
                "Get : Expr object , Token name",
                "Set : Expr object , Token name , Expr value",
                // A this expression keeps its keyword token for scope and error reporting.
                "Super : Token keyword, Token method",
                "This : Token keyword",
                "Grouping : Expr expression",
                "Literal  : Object value",
                "Logical  : Expr left, Token operator, Expr right",
                "Unary    : Token operator, Expr right",
                "Variable : Token name"
        ));

        // Adds blocks alongside variable declarations and other statements.
        defineAst(outputDir, "Stmt", Arrays.asList(
                "Block : List<Stmt> statements",
                // Stores a class name and its methods in the statement tree.
                "Class  : Token name, Expr.Variable superclass, List<Stmt.Function> methods",
                "Expression : Expr expression",
                "Function    : Token name , List<Token> params, List<Stmt> body",
                "If : Expr condition, Stmt thenBranch, Stmt elseBranch",
                "Print      : Expr expression",
                "Return     : Token keyword, Expr value",
                "Var        : Token name, Expr initializer",
                "While      : Expr condition, Stmt body"
        ));
    }

    private static void defineAst(
            String outputDir,
            String baseName,
            List<String> types) throws IOException {

        String path = outputDir + "/" + baseName + ".java";

        try (PrintWriter writer = new PrintWriter(path, "UTF-8")) {

            writer.println("package com.craftinginterpreters.lox;");
            writer.println();
            if (types.stream().anyMatch(type -> type.contains("List<"))) {
                writer.println("import java.util.List;");
                writer.println();
            }
            writer.println("abstract class " + baseName + " {");

            defineVisitor(writer, baseName, types);

            for (String type : types) {
                String className = type.split(":")[0].trim();
                String fields = type.split(":")[1].trim();

                defineType(writer, baseName, className, fields);
            }

            writer.println();
            writer.println("  abstract <R> R accept(Visitor<R> visitor);");
            writer.println("}");
        }
    }

    private static void defineVisitor(
            PrintWriter writer,
            String baseName,
            List<String> types) {

        writer.println("  interface Visitor<R> {");

        for (String type : types) {
            String typeName = type.split(":")[0].trim();

            writer.println(
                    "    R visit" + typeName + baseName +
                            "(" + typeName + " " +
                            baseName.toLowerCase() + ");"
            );
        }

        writer.println("  }");
    }

    private static void defineType(
            PrintWriter writer,
            String baseName,
            String className,
            String fieldList) {

        writer.println();
        writer.println(
                "  static class " + className +
                        " extends " + baseName + " {"
        );

        // Generate constructor.
        writer.println(
                "    " + className + "(" + fieldList + ") {"
        );

        String[] fields = fieldList.split("\\s*,\\s*");

        for (String field : fields) {
            String name = field.split("\\s+")[1];

            writer.println(
                    "      this." + name + " = " + name + ";"
            );
        }

        writer.println("    }");

        // Generate Visitor pattern implementation.
        writer.println();
        writer.println("    @Override");
        writer.println("    <R> R accept(Visitor<R> visitor) {");

        writer.println(
                "      return visitor.visit" +
                        className + baseName + "(this);"
        );

        writer.println("    }");

        // Generate fields.
        writer.println();

        for (String field : fields) {
            writer.println("    final " + field + ";");
        }

        writer.println("  }");
    }
}
