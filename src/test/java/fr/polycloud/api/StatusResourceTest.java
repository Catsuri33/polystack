package fr.polycloud.api;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

@QuarkusTest
class StatusResourceTest {

    @Test
    void statusRepondAvecLeNom() {
        given().when().get("/api/status")
                .then().statusCode(200)
                .body("name", is("PolyCloud"));
    }
}
