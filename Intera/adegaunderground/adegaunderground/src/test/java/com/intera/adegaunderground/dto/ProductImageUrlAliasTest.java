package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Produto;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

/** Compatibilidade com o front da main: "imagemUrl" é aceito na entrada e devolvido na saída, sem coluna nova. */
class ProductImageUrlAliasTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String BASE = "{\"nome\":\"Heineken\",\"preco\":12.50,\"embalagem\":\"GARRAFA\","
            + "\"volumeMl\":600,\"qtdMinima\":2,\"qtdUnidade\":10,\"categoria\":\"BEBIDA_UNIDADE\"";

    private static ProdutoRequestDTO read(String extra) {
        return MAPPER.readValue(BASE + extra + "}", ProdutoRequestDTO.class);
    }

    @Test
    void requestAcceptsImagemUrlAsAliasOfImagem() {
        String url = "https://cdn.exemplo.com/heineken.png";
        assertEquals(url, read(",\"imagemUrl\":\"" + url + "\"").imagem());
        assertEquals(url, read(",\"imagem\":\"" + url + "\"").imagem());
        assertNull(read("").imagem());   // ausente continua significando "mantém"
    }

    @Test
    void aliasKeepsTheColumnLimitOf255() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        String ok = "https://x.com/" + "a".repeat(255 - 14);
        String tooLong = ok + "b";
        assertTrue(validator.validate(read(",\"imagemUrl\":\"" + ok + "\"")).isEmpty());
        assertEquals(1, validator.validate(read(",\"imagemUrl\":\"" + tooLong + "\"")).size());
    }

    @Test
    void responseExposesImagemAndImagemUrlWithTheSameValue() {
        Produto produto = new Produto();
        produto.setNome("Heineken");
        produto.setImagem("https://cdn.exemplo.com/heineken.png");

        JsonNode json = MAPPER.valueToTree(produto);
        assertEquals("https://cdn.exemplo.com/heineken.png", json.get("imagem").asString());
        assertEquals("https://cdn.exemplo.com/heineken.png", json.get("imagemUrl").asString());

        produto.setImagem(null);
        JsonNode semImagem = MAPPER.valueToTree(produto);
        assertTrue(semImagem.has("imagemUrl"));
        assertTrue(semImagem.get("imagemUrl").isNull());
    }
}
