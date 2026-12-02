# KMapper

A Kotlin compiler plugin that automatically generates mapping methods between data classes using a fluent DSL.

## Overview

KMapper is a Kotlin compiler plugin that provides code generation capabilities for mapping between data classes. It uses a fluent DSL syntax with the `mapper` extension function to transform objects from one type to another, with compile-time validation to ensure all required constructor parameters are mapped.

## Features

- **Kotlin 2.0+ Support**: Built with K2 compiler support (Kotlin 2.4.21)
- **Fluent DSL**: Intuitive assignment-based mapping syntax with `property = value`
- **Compile-time Validation**: Ensures all required constructor parameters are mapped
- **IR-Based Generation**: Uses Kotlin's IR (Intermediate Representation) for robust code generation
- **Symmetric Enum Mapping**: When source and target enum entries share the same names, the plugin automatically maps them without additional configuration

## Requirements

- Kotlin 2.4.0 or later
- JVM 17+
- Gradle build system

## Installation

### Using Gradle

Add the plugin to your project's `build.gradle.kts`:

build.gradle.kts
```kotlin
plugins {
    kotlin("jvm") version "2.4.21"
    id("community.flock.kmapper") version "0.0.0-SNAPSHOT"
}
```

settings.gradle.kts
```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        mavenLocal()
//        maven(url="https://central.sonatype.com/repository/maven-snapshots/")
    }
}
```

### Using Maven

Load the KMapper Maven integration by adding it as a dependency of kotlin-maven-plugin. The extension will:
- Auto-register the KMapper Kotlin compiler plugin (transitively on the plugin classpath)
- Ensure the runtime library (compiler-runtime) is on your project compile classpath

Kotlin version used/tested: 2.4.21.

Minimal setup:

```xml

<dependencies>
  <dependency>
      <groupId>community.flock.kmapper</groupId>
      <artifactId>compiler-runtime</artifactId>
      <version>0.0.0-SNAPSHOT</version>
  </dependency>
</dependencies>

```

```xml
<build>
  <plugins>
    <plugin>
      <groupId>org.jetbrains.kotlin</groupId>
      <artifactId>kotlin-maven-plugin</artifactId>
      <version>2.4.21</version>
        ...(other plugin configuration)
      <dependencies>
        <dependency>
          <groupId>community.flock.kmapper</groupId>
          <artifactId>compiler-plugin</artifactId>
          <version>0.0.0-SNAPSHOT</version>
        </dependency>
      </dependencies>
    </plugin>
  </plugins>
</build>
```


Troubleshooting:
- Ensure kotlin-maven-plugin version is 2.4.21 (matching our tested Kotlin version).
- Make sure the KMapper maven-plugin dependency is placed under kotlin-maven-plugin’s <dependencies> (not in the project <dependencies> section).
- In multi-module builds, add the kotlin-maven-plugin configuration in each module that compiles Kotlin (you can use <pluginManagement> in the parent for reuse).
- You can set a property <kmapper.version>0.0.0-SNAPSHOT</kmapper.version> and the extension will use it to resolve the runtime version if needed.

## Usage

### Basic Example

1. Import the mapper functions:

```kotlin
import community.flock.kmapper.mapper
import community.flock.kmapper.ignore
```

2. Define your data classes:

```kotlin
data class User(
    val id: Int, 
    val firstName: String, 
    val lastName: String, 
    val age: Int, 
    val active: Boolean
)

data class UserDto(
    val id: Int,
    val name: String,
    val age: String,
    val active: Boolean = false
)
```

3. Use the mapper DSL to transform objects:

```kotlin
fun main() {
    val user = User(1, "John", "Doe", 99, true)
    val userDto: UserDto = user.mapper {
        age = it.age.toString()
        name = "${it.firstName} ${it.lastName}"
        active.ignore()
    }
    println(userDto) // Output: UserDto(name=John Doe, age=99, active=false)
}
```

### Symmetric Enum Mapping

When your source and target enums have the same entry names, KMapper will map them automatically by name at compile time—no manual conversion needed.

Example:

```kotlin
enum class Status { NEW, ACTIVE, SUSPENDED }
data class User (val name: String, val status: Status)

enum class StatusDto { NEW, ACTIVE, SUSPENDED }
data class UserDto (val name: String, val status: StatusDto)

fun main() {
    val user = User(name = "John Doe", status = Status.ACTIVE)
    val dto: UserDto = user.mapper { }
    println(dto) // UserDto(name=John Doe, status=ACTIVE)
}
```

### Auto-Mapping Identical Classes

When source and target classes share the same property names and types, no lambda is needed:

```kotlin
data class User(val id: Int, val name: String, val age: Int)
data class UserDto(val id: Int, val name: String, val age: Int)

val user = User(id = 1, name = "John Doe", age = 99)
val dto: UserDto = user.mapper()
```

### Nested Object Mapping

KMapper automatically maps nested data classes when their properties match:

```kotlin
data class Address(val street: String, val city: String)
data class Person(val name: String, val address: Address)

data class AddressDto(val street: String, val city: String)
data class PersonDto(val name: String, val address: AddressDto)

val person = Person("John Doe", Address("Main Street", "Hamburg"))
val dto: PersonDto = person.mapper()
// PersonDto(name=John Doe, address=AddressDto(street=Main Street, city=Hamburg))
```

### Value Class Mapping

Value classes are supported when the source and target value classes wrap the same type:

```kotlin
@JvmInline value class Id(val id: Int)
data class User(val id: Id, val name: String)

@JvmInline value class IdDto(val id: Int)
data class UserDto(val id: IdDto, val name: String)

val user = User(id = Id(1), name = "John Doe")
val dto: UserDto = user.mapper()
// UserDto(id=IdDto(id=1), name=John Doe)
```

KMapper also supports automatic **unwrapping** and **wrapping** of value classes:

```kotlin
// Unwrap: value class → primitive
@JvmInline value class Id(val id: Int)
data class User(val id: Id, val name: String)
data class UserDto(val id: Int, val name: String)

val dto: UserDto = User(Id(1), "John Doe").mapper()
// UserDto(id=1, name=John Doe)

// Wrap: primitive → value class
data class Source(val id: Int, val name: String)
data class Target(val id: Id, val name: String)

val target: Target = Source(42, "test").mapper()
// Target(id=Id(id=42), name=test)
```

### Numeric Widening

KMapper implicitly widens numeric types when mapping, following JVM's standard widening conversions:

| Source | Allowed Targets |
|--------|----------------|
| `Byte` | `Short`, `Int`, `Long`, `Float`, `Double` |
| `Short` | `Int`, `Long`, `Float`, `Double` |
| `Int` | `Long`, `Float`, `Double` |
| `Long` | `Float`, `Double` |
| `Float` | `Double` |

```kotlin
data class Source(val value: Int, val name: String)
data class Target(val value: Long, val name: String)

val target: Target = Source(42, "test").mapper()
// Target(value=42, name=test)
```

Narrowing conversions (e.g., `Long` → `Int`) are **not** allowed and will produce a compile-time error.

### List Mapping

Lists of primitives are mapped automatically when types match. Lists of data classes are mapped recursively:

```kotlin
data class Account(val name: String)
data class User(val id: Int, val accounts: List<Account>)

data class AccountDto(val name: String)
data class UserDto(val id: Int, val accounts: List<AccountDto>)

val user = User(id = 1, accounts = listOf(Account("John Doe")))
val dto: UserDto = user.mapper()
// UserDto(id=1, accounts=[Account(name=John Doe)])
```

### Nullable Fields

KMapper handles nullability: a non-nullable source can map to a nullable target, but not the other way around. Nullable targets without a matching source can be explicitly set:

```kotlin
data class Person(val firstName: String)
data class PersonDto(val firstName: String, val lastName: String?)

val dto: PersonDto = Person("John").mapper {
    lastName = null
}
// PersonDto(firstName=John, lastName=null)
```

A nullable nested object, enum, value class or list is converted when present and stays `null` otherwise:

```kotlin
data class Address(val street: String)
data class Person(val name: String, val address: Address?)

data class AddressDto(val street: String)
data class PersonDto(val name: String, val address: AddressDto?)

val dto: PersonDto = Person("John", null).mapper()
// PersonDto(name=John, address=null)
```

### Subtypes

A value is passed through as is whenever its type is a subtype of the parameter type, both for auto-mapped properties and for values assigned in the block:

```kotlin
interface Shape
data class Circle(val radius: Int) : Shape

class UserEntity(val name: String, val roles: MutableSet<String>, val shape: Circle)
data class User(val name: String, val roles: Set<String>, val shape: Shape)

val user: User = UserEntity("John", mutableSetOf("admin"), Circle(1)).mapper()
```

### Inherited Properties

Properties the source inherits, from an abstract or open superclass (at any depth) or from an interface, are source properties just like the ones it declares. An overridden property is read with the type of the override. Inherited properties have to be public or internal; a protected one is not read.

```kotlin
abstract class AbstractCodeEntity(open val code: String)
class ClientEntity(code: String, val name: String) : AbstractCodeEntity(code)

data class Client(val code: String, val name: String)

val client: Client = ClientEntity("C1", "DHL").mapper()
```

### Default Values

Target parameters with default values don't require a mapping when no matching source property exists:

```kotlin
data class Person(val firstName: String)
data class PersonDto(val firstName: String, val lastName: String = "Doe")

val dto: PersonDto = Person("John").mapper()
// PersonDto(firstName=John, lastName=Doe)
```

### Ignoring Fields

Use `ignore()` to skip auto-mapping for a field, falling back to its default value:

```kotlin
data class Person(val firstName: String)
data class PersonDto(val firstName: String = "HELLO")

val dto: PersonDto = Person("John").mapper {
    firstName.ignore()
}
// PersonDto(firstName=HELLO)
```

### Generated Code

The plugin automatically generates the mapping implementation at compile time, replacing the `mapper` function call with the actual object construction code.

### Performance

Because KMapper is a compile-time codegen plugin (no reflection, no runtime registry), the generated code is equivalent to a hand-written constructor call and runtime overhead is essentially zero.

This is verified by JMH benchmarks in [`benchmarks/`](benchmarks/), which compare `mapper { ... }` against hand-written equivalents for both a flat 3-field mapping and a nested mapping with value classes, lists, enums, and numeric widening. The CI pipeline runs the suite on every PR and fails the build if a kmapper benchmark is more than 5× slower than its manual counterpart, guarding against accidental regressions.



Notes:
- Symmetric enum mapping triggers when the target constructor parameter type is an enum and there is a source value of another enum with the same entry names.
- If names differ or you need custom mapping, you can still provide an explicit mapping expression: `status = when(it.status){ SourceStatus.NEW -> TargetStatus.NEW /* ... */ }`.

### IDE Support
The K2 Kotlin IntelliJ plugin supports running third party FIR plugins in the IDE, but this feature is hidden behind a flag.

To enable it, do the following:

- Enable K2 Mode for the Kotlin IntelliJ plugin.
- Open the Registry
- Set the kotlin.k2.only.bundled.compiler.plugins.enabled entry to false.