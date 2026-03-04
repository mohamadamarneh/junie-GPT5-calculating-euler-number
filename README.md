# Junie GPT-5 Calculating Euler Number

This project demonstrates two different algorithms for calculating the mathematical constant **e** (Euler's number) with high precision using Java's `BigDecimal`.

## Features

- **Taylor-Sequential Model**: A simple, single-threaded implementation of the Taylor series for *e*.
- **Parallel-Chunked-Factorial Model**: A multi-threaded approach that calculates chunks of the Taylor series in parallel for faster computation of many digits.
- **Configurable Precision**: Specify the number of decimal places for calculation via command-line arguments.
- **Accuracy Verification**: Compares the result against trusted reference digits for accuracy check.

## Prerequisites

- **Java 8** or higher.
- **Maven** for building the project.

## How to Build

Use Maven to compile the project:

```bash
mvn clean compile
```

## How to Run

You can run the application using Maven's `exec` plugin. By default, it calculates 50,000 digits.

```bash
# Run with default precision (50,000 digits)
mvn exec:java -Dexec.mainClass="org.example.Main"

# Run with custom precision (e.g., 1,000 digits)
mvn exec:java -Dexec.mainClass="org.example.Main" -Dexec.args="1000"
```

The application will output the calculation results for both models, including computation time and accuracy verification.

## Project Structure

- `src/main/java/org/example/Main.java`: Contains the logic for both sequential and parallel models, as well as the benchmark runner.
- `pom.xml`: Maven configuration file.

## GitHub Repository

This project is hosted on GitHub: [https://github.com/mohamadamarneh/junie-GPT5-calculating-euler-number](https://github.com/mohamadamarneh/junie-GPT5-calculating-euler-number)
