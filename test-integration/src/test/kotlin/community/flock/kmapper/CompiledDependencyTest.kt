package community.flock.kmapper

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Source and target classes that come from another, already compiled, module. */
class CompiledDependencyTest {

    val options = IntegrationTest.Options(
        kotlinVersion = "2.4.21",
    )

    @Test
    fun shouldSuccess_defaultValuesOfCompiledTarget() {
        IntegrationTest(options)
            .libraryFile("Lib.kt") {
                $$"""
                |package lib
                |
                |import java.util.UUID
                |
                |class ClientEntity(
                |  val id: Long = 0,
                |  val code: String = UUID.randomUUID().toString(),
                |  val name: String,
                |)
                |
                |data class ClientForm(val name: String)
                |
                |class UserEntity(val id: Long, val name: String, val authorities: MutableSet<String>)
                |data class User(val internalId: Long, val name: String, val authorities: Set<String>)
                |
                |data class Address(val street: String)
                |data class Person(val name: String, val address: Address?)
                |data class AddressDto(val street: String, val country: String = "NL")
                |data class PersonDto(val name: String, val address: AddressDto?)
                |
                """.trimMargin()
            }
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |import lib.*
                |
                |fun ClientForm.toEntity(): ClientEntity = mapper()
                |
                |fun main() {
                |  val entity = ClientForm("DHL").toEntity()
                |  println("${entity.id} ${entity.name} ${entity.code.length}")
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("0 DHL 36"), "Expected 0 DHL 36 in output")
            }
    }

    @Test
    fun shouldSuccess_mutableSetToSetOfCompiledTypes() {
        IntegrationTest(options)
            .libraryFile("Lib.kt") {
                $$"""
                |package lib
                |
                |import java.util.UUID
                |
                |class ClientEntity(
                |  val id: Long = 0,
                |  val code: String = UUID.randomUUID().toString(),
                |  val name: String,
                |)
                |
                |data class ClientForm(val name: String)
                |
                |class UserEntity(val id: Long, val name: String, val authorities: MutableSet<String>)
                |data class User(val internalId: Long, val name: String, val authorities: Set<String>)
                |
                |data class Address(val street: String)
                |data class Person(val name: String, val address: Address?)
                |data class AddressDto(val street: String, val country: String = "NL")
                |data class PersonDto(val name: String, val address: AddressDto?)
                |
                """.trimMargin()
            }
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |import lib.*
                |
                |fun UserEntity.toDomain(): User = mapper { internalId = it.id }
                |
                |fun main() {
                |  println(UserEntity(1, "John", mutableSetOf("read")).toDomain())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("User(internalId=1, name=John, authorities=[read])"), "Expected User(internalId=1, name=John, authorities=[read]) in output")
            }
    }

    @Test
    fun shouldSuccess_nestedCompiledTypes() {
        IntegrationTest(options)
            .libraryFile("Lib.kt") {
                $$"""
                |package lib
                |
                |import java.util.UUID
                |
                |class ClientEntity(
                |  val id: Long = 0,
                |  val code: String = UUID.randomUUID().toString(),
                |  val name: String,
                |)
                |
                |data class ClientForm(val name: String)
                |
                |class UserEntity(val id: Long, val name: String, val authorities: MutableSet<String>)
                |data class User(val internalId: Long, val name: String, val authorities: Set<String>)
                |
                |data class Address(val street: String)
                |data class Person(val name: String, val address: Address?)
                |data class AddressDto(val street: String, val country: String = "NL")
                |data class PersonDto(val name: String, val address: AddressDto?)
                |
                """.trimMargin()
            }
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |import lib.*
                |
                |fun Person.toDto(): PersonDto = mapper()
                |
                |fun main() {
                |  println(Person("John", Address("Main Street")).toDto())
                |  println(Person("Jane", null).toDto())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("PersonDto(name=John, address=AddressDto(street=Main Street, country=NL))"), "Expected PersonDto(name=John, address=AddressDto(street=Main Street, country=NL)) in output")
                assertTrue(output.contains("PersonDto(name=Jane, address=null)"), "Expected PersonDto(name=Jane, address=null) in output")
            }
    }

    @Test
    fun shouldFail_missingFieldOfCompiledTarget() {
        IntegrationTest(options)
            .libraryFile("Lib.kt") {
                $$"""
                |package lib
                |
                |import java.util.UUID
                |
                |class ClientEntity(
                |  val id: Long = 0,
                |  val code: String = UUID.randomUUID().toString(),
                |  val name: String,
                |)
                |
                |data class ClientForm(val name: String)
                |
                |class UserEntity(val id: Long, val name: String, val authorities: MutableSet<String>)
                |data class User(val internalId: Long, val name: String, val authorities: Set<String>)
                |
                |data class Address(val street: String)
                |data class Person(val name: String, val address: Address?)
                |data class AddressDto(val street: String, val country: String = "NL")
                |data class PersonDto(val name: String, val address: AddressDto?)
                |
                """.trimMargin()
            }
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |import lib.*
                |
                |fun UserEntity.toDomain(): User = mapper()
                |
                |fun main() {
                |  println(UserEntity(1, "John", mutableSetOf("read")).toDomain())
                |}
                |
                """.trimMargin()
            }
            .compileFail { output ->
                assertTrue(output.contains("Missing mapping for: internalId"), "Expected Missing mapping for: internalId in output")
            }
    }
}
