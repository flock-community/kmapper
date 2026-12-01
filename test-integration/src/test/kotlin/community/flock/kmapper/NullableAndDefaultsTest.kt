package community.flock.kmapper

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NullableAndDefaultsTest {

    val options = IntegrationTest.Options(
        kotlinVersion = "2.4.21",
    )

    @Test
    fun shouldFail_nullableFieldsFromNullable() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Person(val firstName: String, val lastName: String?)
                |data class PersonDto(val firstName: String, val lastName: String)
                |
                |fun main() {
                |  val person = Person(firstName="John", lastName=null)
                |  val dto:PersonDto = person.mapper()
                |  println(dto)
                |}
                |
                """.trimMargin()
            }
            .compileFail{ output ->
                assertTrue(
                    output.contains("Missing mapping for: lastName"),
                    "Missing mapping for: lastName)"
                )
            }
    }

    @Test
    fun shouldSuccess_nullableFieldsToNullable() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Person(val firstName: String, val lastName: String)
                |data class PersonDto(val firstName: String, val lastName: String?)
                |
                |fun main() {
                |  val person = Person(firstName="John", lastName="Doe")
                |  val dto:PersonDto = person.mapper()
                |  println(dto)
                |}
                |
                """.trimMargin()
            }
            .compileSuccess{ output ->
                assertTrue(
                    output.contains("PersonDto(firstName=John, lastName=Doe)"),
                    "PersonDto(firstName=John, lastName=Doe)"
                )
            }
    }

    @Test
    fun shouldSuccess_nullableFieldsIgnoreNullableField() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Person(val firstName: String)
                |data class PersonDto(val firstName: String, val lastName: String?)
                |
                |fun main() {
                |  val person = Person(firstName="John")
                |  val dto:PersonDto = person.mapper{
                |    lastName = null
                |  }
                |  println(dto)
                |}
                |
                """.trimMargin()
            }
            .compileSuccess{ output ->
                assertTrue(
                    output.contains("PersonDto(firstName=John, lastName=null)"),
                    "PersonDto(firstName=John, lastName=null)"
                )
            }
    }

    @Test
    fun shouldSuccess_defaultValues() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Person(val firstName: String)
                |data class PersonDto(val firstName: String, val lastName: String = "Doe")
                |
                |fun main() {
                |  val person = Person(firstName="John")
                |  val dto:PersonDto = person.mapper()
                |  println(dto)
                |}
                |
                """.trimMargin()
            }
            .compileSuccess{ output ->
                assertTrue(
                    output.contains("PersonDto(firstName=John, lastName=Doe)"),
                    "PersonDto(firstName=John, lastName=Doe)"
                )
            }
    }

    @Test
    fun shouldSuccess_overwriteValue() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Person(val firstName: String)
                |data class PersonDto(val firstName: String)
                |
                |fun main() {
                |  val person = Person(firstName="John")
                |  val dto:PersonDto = person.mapper {
                |    firstName = "HELLO"
                |  }
                |  println(dto)
                |}
                |
                """.trimMargin()
            }
            .compileSuccess{ output ->
                assertTrue(
                    output.contains("PersonDto(firstName=HELLO)"),
                    "PersonDto(firstName=HELLO)"
                )
            }
    }

    @Test
    fun shouldSuccess_ignoreValue() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |import community.flock.kmapper.ignore
                |
                |data class Person(val firstName: String)
                |data class PersonDto(val firstName: String = "HELLO")
                |
                |fun main() {
                |  val person = Person(firstName="John")
                |  val dto:PersonDto = person.mapper {
                |    firstName.ignore()
                |  }
                |  println(dto)
                |}
                |
                """.trimMargin()
            }
            .compileSuccess{ output ->
                assertTrue(
                    output.contains("PersonDto(firstName=HELLO)"),
                    "PersonDto(firstName=HELLO)"
                )
            }
    }

    @Test
    fun shouldSuccess_nullableNestedObject() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Address(val street: String, val city: String)
                |data class Person(val name: String, val address: Address?)
                |
                |data class AddressDto(val street: String, val city: String)
                |data class PersonDto(val name: String, val address: AddressDto?)
                |
                |fun Person.toDto(): PersonDto = mapper()
                |fun Person.toShoutingDto(): PersonDto = mapper { name = it.name.uppercase() }
                |
                |fun main() {
                |  println(Person("with address", Address("Main Street", "Hamburg")).toDto())
                |  println(Person("without address", null).toDto())
                |  println(Person("in block", null).toShoutingDto())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("PersonDto(name=with address, address=AddressDto(street=Main Street, city=Hamburg))"), "Expected PersonDto(name=with address, address=AddressDto(street=Main Street, city=Hamburg)) in output")
                assertTrue(output.contains("PersonDto(name=without address, address=null)"), "Expected PersonDto(name=without address, address=null) in output")
                assertTrue(output.contains("PersonDto(name=IN BLOCK, address=null)"), "Expected PersonDto(name=IN BLOCK, address=null) in output")
            }
    }

    @Test
    fun shouldSuccess_nullableConvertedFields() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |enum class Color { RED, GREEN }
                |enum class ColorDto { RED, GREEN, BLUE }
                |@JvmInline
                |value class Id(val value: String)
                |data class Item(val amount: Int)
                |data class ItemDto(val amount: Long)
                |
                |data class Source(val id: Id?, val color: Color?, val items: List<Item>?, val count: Int?)
                |data class Target(val id: String?, val color: ColorDto?, val items: List<ItemDto>?, val count: Long?)
                |
                |fun Source.toTarget(): Target = mapper()
                |
                |fun main() {
                |  println(Source(Id("a"), Color.GREEN, listOf(Item(1)), 2).toTarget())
                |  println(Source(null, null, null, null).toTarget())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("Target(id=a, color=GREEN, items=[ItemDto(amount=1)], count=2)"), "Expected Target(id=a, color=GREEN, items=[ItemDto(amount=1)], count=2) in output")
                assertTrue(output.contains("Target(id=null, color=null, items=null, count=null)"), "Expected Target(id=null, color=null, items=null, count=null) in output")
            }
    }

    @Test
    fun shouldFail_nullableNestedObjectToNonNullable() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Address(val street: String)
                |data class Person(val name: String, val address: Address?)
                |
                |data class AddressDto(val street: String)
                |data class PersonDto(val name: String, val address: AddressDto)
                |
                |fun Person.toDto(): PersonDto = mapper()
                |
                |fun main() {
                |  println(Person("John", null).toDto())
                |}
                |
                """.trimMargin()
            }
            .compileFail { output ->
                assertTrue(output.contains("Missing mapping for: address"), "Expected Missing mapping for: address in output")
            }
    }

    @Test
    fun shouldSuccess_nestedDefaultValue() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Address(val street: String)
                |data class Person(val name: String, val address: Address)
                |
                |data class AddressDto(val street: String, val country: String = "NL")
                |data class PersonDto(val name: String, val address: AddressDto, val id: Int = 1, val label: String = "$name-$id")
                |
                |fun Person.toDto(): PersonDto = mapper()
                |
                |fun main() {
                |  println(Person("John", Address("Main Street")).toDto())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("PersonDto(name=John, address=AddressDto(street=Main Street, country=NL), id=1, label=John-1)"), "Expected PersonDto(name=John, address=AddressDto(street=Main Street, country=NL), id=1, label=John-1) in output")
            }
    }
}
