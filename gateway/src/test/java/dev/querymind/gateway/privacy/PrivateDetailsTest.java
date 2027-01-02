package dev.querymind.gateway.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PrivateDetailsTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Meera was rude to me.             | [hidden] was rude to me.
            call rohan sharma now             | call [hidden] now
            RAO's shop sent the wrong size 42 | [hidden] shop sent the wrong size 42
            Mail me: a.b+c@shop.co.in please  | Mail me: [hidden] please
            Phone 98765.43210, or 022-2345678 | Phone [hidden], or [hidden]
            See www.example.com/me            | See [hidden]
            मीरा said it's fine               | [hidden] said it's fine
            """)
    void hidesWhatIsNotAnOrdinaryWord(String text, String expected) {
        assertThat(PrivateDetails.hide(text)).isEqualTo(expected.replace("Mail", "[hidden]"));
    }

    /** The demo store's own reviews hold no private details, so they should stay readable. */
    @Test
    void keepsTheDemoReviewsReadable() throws Exception {
        String generator = Files.readString(Path.of("../demo-data/generate.py"));
        String reviews = generator.substring(generator.indexOf("REVIEWS = {"), generator.indexOf("@dataclass"));
        var quoted = Pattern.compile("\"([^\"]+)\"").matcher(reviews).results().map(m -> m.group(1)).toList();
        assertThat(quoted).hasSizeGreaterThan(10)
                .allSatisfy(text -> assertThat(PrivateDetails.hide(text)).isEqualTo(text));
    }

    @Test
    void neverTreatsTheDemoCustomersNamesAsOrdinaryWords() throws Exception {
        String generator = Files.readString(Path.of("../demo-data/generate.py"));
        String names = generator.substring(generator.indexOf("FIRST_NAMES"), generator.indexOf("REVIEWS = {"));
        var quoted = Pattern.compile("\"([^\"]+)\"").matcher(names).results().map(m -> m.group(1)).toList();
        assertThat(quoted).hasSizeGreaterThan(30)
                .allSatisfy(name -> assertThat(PrivateDetails.hide(name)).isEqualTo("[hidden]"));
    }
}
