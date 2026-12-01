package community.flock.kmapper

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Values whose type is not the exact parameter type but is accepted by, or convertible to, it. */
class SubtypeMappingTest {

    val options = IntegrationTest.Options(
        kotlinVersion = "2.4.21",
    )

    @Test
    fun shouldSuccess_mutableCollectionToReadOnly() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |class UserEntity(val name: String, val authorities: MutableSet<String>, val roles: MutableList<String>)
                |data class User(val name: String, val authorities: Set<String>, val roles: List<String>)
                |
                |fun UserEntity.auto(): User = mapper()
                |fun UserEntity.explicit(): User = mapper { authorities = it.authorities }
                |
                |fun main() {
                |  val entity = UserEntity("John", mutableSetOf("read"), mutableListOf("admin"))
                |  println("auto " + entity.auto())
                |  println("explicit " + entity.explicit())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("auto User(name=John, authorities=[read], roles=[admin])"), "Expected auto User(name=John, authorities=[read], roles=[admin]) in output")
                assertTrue(output.contains("explicit User(name=John, authorities=[read], roles=[admin])"), "Expected explicit User(name=John, authorities=[read], roles=[admin]) in output")
            }
    }

    @Test
    fun shouldSuccess_subtypeOfParameterType() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |interface Shape
                |data class Circle(val r: Int) : Shape
                |
                |data class Src(val name: String, val shape: Circle)
                |data class Dst(val name: String, val shape: Shape)
                |
                |fun Src.auto(): Dst = mapper()
                |fun Src.explicit(): Dst = mapper { shape = it.shape }
                |fun Src.literal(): Dst = mapper { shape = Circle(1) }
                |
                |fun main() {
                |  val src = Src("s", Circle(3))
                |  println("auto " + src.auto())
                |  println("explicit " + src.explicit())
                |  println("literal " + src.literal())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("auto Dst(name=s, shape=Circle(r=3))"), "Expected auto Dst(name=s, shape=Circle(r=3)) in output")
                assertTrue(output.contains("explicit Dst(name=s, shape=Circle(r=3))"), "Expected explicit Dst(name=s, shape=Circle(r=3)) in output")
                assertTrue(output.contains("literal Dst(name=s, shape=Circle(r=1))"), "Expected literal Dst(name=s, shape=Circle(r=1)) in output")
            }
    }

    @Test
    fun shouldSuccess_nullForSameNamedCollection() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Account(val id: Long)
                |data class User(val name: String, val accounts: Set<Account>)
                |
                |data class AccountDto(val id: Long)
                |data class UserDto(val name: String, val accounts: List<AccountDto>?)
                |
                |fun User.toSummary(): UserDto = mapper { accounts = null }
                |
                |fun main() {
                |  println(User("John", setOf(Account(1))).toSummary())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("UserDto(name=John, accounts=null)"), "Expected UserDto(name=John, accounts=null) in output")
            }
    }

    @Test
    fun shouldSuccess_explicitValueIsConverted() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Address(val street: String)
                |data class Person(val name: String, val home: Address)
                |
                |data class AddressDto(val street: String)
                |data class PersonDto(val name: String, val age: Long, val address: AddressDto)
                |
                |fun Person.toDto(): PersonDto = mapper {
                |  age = 30
                |  address = it.home
                |}
                |
                |fun main() {
                |  println(Person("John", Address("Main Street")).toDto())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("PersonDto(name=John, age=30, address=AddressDto(street=Main Street))"), "Expected PersonDto(name=John, age=30, address=AddressDto(street=Main Street)) in output")
            }
    }

    @Test
    fun shouldFail_unrelatedTypeAssigned() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Person(val name: String)
                |data class PersonDto(val name: String, val age: Int)
                |
                |fun Person.toDto(): PersonDto = mapper { age = "thirty" }
                |
                |fun main() {
                |  println(Person("John").toDto())
                |}
                |
                """.trimMargin()
            }
            .compileFail { output ->
                assertTrue(output.contains("Missing mapping for: age"), "Expected Missing mapping for: age in output")
            }
    }

    @Test
    fun shouldFail_setOfDifferentElements() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |data class Account(val id: Long)
                |data class User(val accounts: Set<Account>)
                |
                |data class AccountDto(val id: Long)
                |data class UserDto(val accounts: Set<AccountDto>)
                |
                |fun User.toDto(): UserDto = mapper()
                |
                |fun main() {
                |  println(User(setOf(Account(1))).toDto())
                |}
                |
                """.trimMargin()
            }
            .compileFail { output ->
                assertTrue(output.contains("Missing mapping for: accounts"), "Expected Missing mapping for: accounts in output")
            }
    }
}
