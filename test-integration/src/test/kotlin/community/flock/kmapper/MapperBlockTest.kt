package community.flock.kmapper

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What may be written in and around a `mapper { }` block. */
class MapperBlockTest {

    val options = IntegrationTest.Options(
        kotlinVersion = "2.4.21",
    )

    @Test
    fun shouldCompile_valInitialisedInInitBlock() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |class Totals(val available: Int, val used: Int) {
                |  val remaining: Int
                |  val percentage: Int
                |
                |  init {
                |    remaining = available - used
                |    percentage = remaining * 100 / available
                |  }
                |}
                |
                |class Label {
                |  val text: String
                |
                |  constructor(value: Int) {
                |    text = "#$value"
                |  }
                |}
                |
                |fun main() {
                |  val totals = Totals(10, 4)
                |  println("remaining=${totals.remaining} percentage=${totals.percentage} label=${Label(7).text}")
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("remaining=6 percentage=60 label=#7"), "Expected remaining=6 percentage=60 label=#7 in output")
            }
    }

    @Test
    fun shouldFail_valReassignedOutsideMapperBlock() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Person(val name: String)
                |data class PersonDto(val name: String)
                |
                |fun main() {
                |  val person = Person("John")
                |  person.apply { name = "Jane" }
                |  val dto: PersonDto = person.mapper { with(person) { name = "Jane" } }
                |  println(dto)
                |}
                |
                """.trimMargin()
            }
            .compileFail { output ->
                assertTrue(output.contains("App.kt:10:18 'name' is a 'val' and cannot be reassigned"), "Expected App.kt:10:18 'name' is a 'val' and cannot be reassigned in output")
                assertTrue(output.contains("App.kt:11:55 'name' is a 'val' and cannot be reassigned"), "Expected App.kt:11:55 'name' is a 'val' and cannot be reassigned in output")
            }
    }

    @Test
    fun shouldSuccess_nestedLambdasInBlock() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Form(val date: String?, val tags: List<String>)
                |
                |data class OneLevel(val tags: List<String>)
                |data class TwoLevels(val length: Int?)
                |data class TwoLevelsParse(val year: Int?)
                |
                |fun Form.oneLevel(): OneLevel = mapper { tags = it.tags.map { tag -> tag.uppercase() } }
                |
                |fun Form.twoLevels(): TwoLevels = mapper { length = it.date?.let { d -> runCatching { d.length }.getOrElse { -1 } } }
                |
                |fun Form.twoLevelsParse(): TwoLevelsParse =
                |  mapper {
                |    year = it.date?.let { d -> runCatching { d.take(4).toInt() }.getOrElse { e -> throw IllegalStateException("not a date: $d", e) } }
                |  }
                |
                |fun main() {
                |  val form = Form(date = "2024-05-03", tags = listOf("a", "b"))
                |  println(form.oneLevel())
                |  println(form.twoLevels())
                |  println(form.twoLevelsParse())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("OneLevel(tags=[A, B])"), "Expected OneLevel(tags=[A, B]) in output")
                assertTrue(output.contains("TwoLevels(length=10)"), "Expected TwoLevels(length=10) in output")
                assertTrue(output.contains("TwoLevelsParse(year=2024)"), "Expected TwoLevelsParse(year=2024) in output")
            }
    }

    @Test
    fun shouldSuccess_receiverEvaluatedOnce() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Address(val street: String)
                |data class Person(val name: String, val age: Int, val address: Address)
                |
                |data class AddressDto(val street: String)
                |data class PersonDto(val name: String, val age: Int, val address: AddressDto)
                |
                |var calls = 0
                |fun load(): Person {
                |  calls++
                |  return Person("John", 30, Address("Main Street"))
                |}
                |
                |fun main() {
                |  val dto: PersonDto = load().mapper { name = it.name.uppercase() }
                |  println("$dto calls=$calls")
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("PersonDto(name=JOHN, age=30, address=AddressDto(street=Main Street)) calls=1"), "Expected PersonDto(name=JOHN, age=30, address=AddressDto(street=Main Street)) calls=1 in output")
            }
    }
}
