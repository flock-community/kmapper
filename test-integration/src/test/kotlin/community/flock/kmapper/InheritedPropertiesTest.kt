package community.flock.kmapper

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Source properties the source class does not declare itself but inherits. */
class InheritedPropertiesTest {

    val options = IntegrationTest.Options(
        kotlinVersion = "2.4.21",
    )

    @Test
    fun shouldSuccess_propertyFromAbstractSuperclass() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |abstract class AbstractCodeEntity(
                |  open val code: String,
                |)
                |
                |class ClientEntity(
                |  code: String,
                |  val id: Long,
                |  val name: String,
                |) : AbstractCodeEntity(code)
                |
                |data class Client(val code: String, val name: String)
                |data class ClientWithId(val internalId: Long, val code: String, val name: String)
                |
                |fun ClientEntity.auto(): Client = mapper()
                |fun ClientEntity.block(): ClientWithId = mapper { internalId = it.id }
                |
                |fun main() {
                |  val entity = ClientEntity("C1", 7, "DHL")
                |  println("auto " + entity.auto())
                |  println("block " + entity.block())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("auto Client(code=C1, name=DHL)"), "Expected auto Client(code=C1, name=DHL) in output")
                assertTrue(output.contains("block ClientWithId(internalId=7, code=C1, name=DHL)"), "Expected block ClientWithId(internalId=7, code=C1, name=DHL) in output")
            }
    }

    @Test
    fun shouldSuccess_twoLevelsOfInheritance() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |import java.util.UUID
                |
                |abstract class AbstractIdEntity(
                |  open val id: Long = 0,
                |)
                |
                |abstract class AbstractCodeEntity(
                |  id: Long = 0,
                |  open val code: String = UUID.randomUUID().toString(),
                |) : AbstractIdEntity(id)
                |
                |open class NamedEntity(
                |  id: Long = 0,
                |  code: String = UUID.randomUUID().toString(),
                |  val name: String,
                |) : AbstractCodeEntity(id, code)
                |
                |class ClientEntity(
                |  id: Long = 0,
                |  code: String = UUID.randomUUID().toString(),
                |  name: String,
                |  val active: Boolean,
                |) : NamedEntity(id, code, name)
                |
                |data class Client(val id: Long, val code: String, val name: String, val active: Boolean)
                |
                |fun ClientEntity.toDomain(): Client = mapper()
                |
                |fun main() {
                |  println(ClientEntity(1, "C1", "DHL", true).toDomain())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("Client(id=1, code=C1, name=DHL, active=true)"), "Expected Client(id=1, code=C1, name=DHL, active=true) in output")
            }
    }

    @Test
    fun shouldSuccess_overriddenPropertyHasTypeOfOverride() {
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
                |abstract class Drawing(open val shape: Shape, val title: String)
                |class CircleDrawing(override val shape: Circle, title: String) : Drawing(shape, title)
                |
                |data class CircleDto(val shape: Circle, val title: String)
                |
                |fun CircleDrawing.toDto(): CircleDto = mapper()
                |
                |fun main() {
                |  println(CircleDrawing(Circle(3), "round").toDto())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("CircleDto(shape=Circle(r=3), title=round)"), "Expected CircleDto(shape=Circle(r=3), title=round) in output")
            }
    }

    @Test
    fun shouldSuccess_propertyOfGenericSuperclass() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |abstract class Entity<ID>(val id: ID)
                |class ClientEntity(id: Long, val name: String) : Entity<Long>(id)
                |
                |data class Client(val id: Long, val name: String)
                |
                |fun ClientEntity.toDomain(): Client = mapper()
                |
                |fun main() {
                |  println(ClientEntity(1, "DHL").toDomain())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("Client(id=1, name=DHL)"), "Expected Client(id=1, name=DHL) in output")
            }
    }

    @Test
    fun shouldSuccess_propertyFromInterface() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |interface Coded {
                |  val code: String
                |}
                |
                |abstract class AbstractCodeEntity(override val code: String) : Coded
                |class ClientEntity(code: String, val name: String) : AbstractCodeEntity(code)
                |
                |data class Client(val code: String, val name: String)
                |
                |fun ClientEntity.toDomain(): Client = mapper()
                |fun Coded.toClient(): Client = mapper { name = "unknown" }
                |
                |fun main() {
                |  println("entity " + ClientEntity("C1", "DHL").toDomain())
                |  println("interface " + ClientEntity("C2", "UPS").toClient())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("entity Client(code=C1, name=DHL)"), "Expected entity Client(code=C1, name=DHL) in output")
                assertTrue(output.contains("interface Client(code=C2, name=unknown)"), "Expected interface Client(code=C2, name=unknown) in output")
            }
    }

    @Test
    fun shouldSuccess_explicitAssignmentWinsOverInheritedProperty() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |abstract class AbstractCodeEntity(open val code: String)
                |class ClientEntity(code: String, val name: String) : AbstractCodeEntity(code)
                |
                |data class Client(val code: String, val name: String)
                |
                |fun ClientEntity.toDomain(): Client = mapper { code = it.code.lowercase() }
                |
                |fun main() {
                |  println(ClientEntity("C1", "DHL").toDomain())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("Client(code=c1, name=DHL)"), "Expected Client(code=c1, name=DHL) in output")
            }
    }

    @Test
    fun shouldSuccess_inheritedPropertyOfNestedSource() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |abstract class AbstractCodeEntity(open val code: String)
                |class ClientEntity(code: String, val name: String) : AbstractCodeEntity(code)
                |class ProjectEntity(code: String, val client: ClientEntity, val clients: List<ClientEntity>) : AbstractCodeEntity(code)
                |
                |data class Client(val code: String, val name: String)
                |data class Project(val code: String, val client: Client, val clients: List<Client>)
                |
                |fun ProjectEntity.toDomain(): Project = mapper()
                |
                |fun main() {
                |  val client = ClientEntity("C1", "DHL")
                |  println(ProjectEntity("P1", client, listOf(client)).toDomain())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(
                    output.contains("Project(code=P1, client=Client(code=C1, name=DHL), clients=[Client(code=C1, name=DHL)])"),
                    "Expected Project(code=P1, client=Client(code=C1, name=DHL), clients=[Client(code=C1, name=DHL)]) in output"
                )
            }
    }

    @Test
    fun shouldSuccess_superclassFromCompiledDependency() {
        IntegrationTest(options)
            .libraryFile("Lib.kt") {
                $$"""
                |package lib
                |
                |import java.util.UUID
                |
                |abstract class AbstractIdEntity(
                |  open val id: Long = 0,
                |)
                |
                |abstract class AbstractCodeEntity(
                |  id: Long = 0,
                |  open val code: String = UUID.randomUUID().toString(),
                |) : AbstractIdEntity(id)
                |
                |class UserEntity(id: Long, code: String, val name: String) : AbstractCodeEntity(id, code)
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
                |class ClientEntity(id: Long, code: String, val name: String) : AbstractCodeEntity(id, code)
                |
                |data class Client(val internalId: Long, val code: String, val name: String)
                |data class User(val id: Long, val code: String, val name: String)
                |
                |fun ClientEntity.toDomain(): Client = mapper { internalId = it.id }
                |fun UserEntity.toDomain(): User = mapper()
                |
                |fun main() {
                |  println(ClientEntity(1, "C1", "DHL").toDomain())
                |  println(UserEntity(2, "U1", "John").toDomain())
                |}
                |
                """.trimMargin()
            }
            .compileSuccess { output ->
                assertTrue(output.contains("Client(internalId=1, code=C1, name=DHL)"), "Expected Client(internalId=1, code=C1, name=DHL) in output")
                assertTrue(output.contains("User(id=2, code=U1, name=John)"), "Expected User(id=2, code=U1, name=John) in output")
            }
    }

    @Test
    fun shouldFail_protectedPropertyOfSuperclass() {
        IntegrationTest(options)
            .file("App.kt") {
                $$"""
                |package sample
                |
                |import community.flock.kmapper.mapper
                |
                |abstract class AbstractCodeEntity(protected val code: String)
                |class ClientEntity(code: String, val name: String) : AbstractCodeEntity(code)
                |
                |data class Client(val code: String, val name: String)
                |
                |fun ClientEntity.toDomain(): Client = mapper()
                |
                |fun main() {
                |  println(ClientEntity("C1", "DHL").toDomain())
                |}
                |
                """.trimMargin()
            }
            .compileFail { output ->
                assertTrue(output.contains("Missing mapping for: code"), "Expected Missing mapping for: code in output")
            }
    }
}
