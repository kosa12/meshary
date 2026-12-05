package io.printory.exception;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new FailingController())
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void reportsUnexpectedErrorsWithAReferenceAndSafeMessage() throws Exception {
        mvc.perform(get("/failure"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("internal_error"))
                .andExpect(jsonPath("$.detail").value("Printory could not complete the request."))
                .andExpect(jsonPath("$.reference").isString())
                .andExpect(content().string(not(containsString("sensitive detail"))));
    }

    @Test
    void preservesAllowHeaderForUnsupportedMethods() throws Exception {
        mvc.perform(post("/failure"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", containsString("GET")))
                .andExpect(jsonPath("$.code").value("method_not_allowed"));
    }

    @Test
    void describesUnavailableResponseFormats() throws Exception {
        mvc.perform(get("/json-only").accept("application/xml"))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.code").value("response_format_unavailable"));
    }

    @ParameterizedTest
    @CsvSource({"413,request_too_large", "422,request_rejected", "503,internal_error"})
    void preservesFrameworkStatusWithoutExposingInternalDetails(int statusCode, String code) throws Exception {
        var result = mvc.perform(get("/failure/status").param("code", Integer.toString(statusCode)))
                .andExpect(status().is(statusCode))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(content().string(not(containsString("sensitive detail"))));
        if (statusCode == 503) {
            result.andExpect(jsonPath("$.reference").isString());
        }
    }

    @RestController
    static class FailingController {
        @GetMapping("/failure")
        void fail() {
            throw new IllegalStateException("sensitive detail");
        }

        @GetMapping(path = "/json-only", produces = "application/json")
        String jsonOnly() {
            return "{}";
        }

        @GetMapping("/failure/status")
        void failWithStatus(@RequestParam int code) {
            throw new ResponseStatusException(HttpStatusCode.valueOf(code), "sensitive detail");
        }
    }
}
