package com.intera.adegaunderground.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.ErrorResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.PropertyBindingException;

import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ArithmeticException.class)
    public ResponseEntity<Map<String, Object>> handleQuantityOverflow(ArithmeticException ex) {
        logger.warn("request_rejected reason=quantity_overflow");
        return ResponseEntity.badRequest().body(Map.of(
                "timestamp", Instant.now().toString(),
                "message", "Quantidade fora do intervalo permitido."
        ));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            ServletRequestBindingException.class,
            HttpMediaTypeNotSupportedException.class,
            HttpRequestMethodNotSupportedException.class,
            NoResourceFoundException.class,
            MultipartException.class
    })
    public ResponseEntity<Map<String, Object>> handleRequestError(Exception ex) {
        HttpStatusCode status = ex instanceof ErrorResponse error
                ? error.getStatusCode() : HttpStatus.BAD_REQUEST;
        String message;
        if (ex instanceof HttpMessageNotReadableException) {
            message = mensagemCorpoInvalido(ex);
        } else if (ex instanceof HttpRequestMethodNotSupportedException) {
            message = "Método HTTP não permitido para esta rota.";
        } else if (ex instanceof HttpMediaTypeNotSupportedException) {
            message = "Content-Type não suportado para esta requisição.";
        } else if (ex instanceof NoResourceFoundException) {
            message = "Rota não encontrada.";
        } else if (ex instanceof MaxUploadSizeExceededException) {
            message = "Arquivo excede o tamanho permitido.";
        } else if (ex instanceof MultipartException) {
            message = "Envie multipart/form-data com o campo arquivo.";
        } else {
            message = "Parâmetro obrigatório ausente ou inválido: " + ex.getMessage();
        }
        logger.warn("request_rejected status={} type={}", status.value(), ex.getClass().getSimpleName());
        var response = ResponseEntity.status(status);
        if (ex instanceof ErrorResponse error) {
            response.headers(error.getHeaders());
        }
        return response.body(Map.of("timestamp", Instant.now().toString(), "message", message));
    }

    static final String CORPO_INVALIDO = "Envie um corpo JSON válido com os campos e tipos esperados.";

    /**
     * Valor com formato/tipo errado num campo (enum desconhecido, texto onde se espera número, etc.) vira
     * {@code Valor inválido para "campo". ...}; para enum, lista os valores aceitos. JSON malformado (erro de
     * sintaxe) e qualquer outro caso mantêm {@link #CORPO_INVALIDO}. Nunca expõe nome de classe nem o valor enviado.
     */
    static String mensagemCorpoInvalido(Throwable ex) {
        for (Throwable causa = ex; causa != null; causa = causa.getCause()) {
            if (causa instanceof MismatchedInputException erro && !(erro instanceof PropertyBindingException)) {
                String campo = caminho(erro);
                if (campo == null) {
                    return CORPO_INVALIDO;
                }
                return "Valor inválido para \"" + campo + "\"." + dica(erro.getTargetType());
            }
            if (causa == causa.getCause()) {
                break;
            }
        }
        return CORPO_INVALIDO;
    }

    /** Caminho do campo no corpo, ex. {@code embalagem} ou {@code itens[0].quantidade}; null se não houver. */
    private static String caminho(DatabindException erro) {
        StringBuilder sb = new StringBuilder();
        for (var ref : erro.getPath()) {
            if (ref.getPropertyName() != null) {
                if (!sb.isEmpty()) {
                    sb.append('.');
                }
                sb.append(ref.getPropertyName());
            } else if (ref.getIndex() >= 0) {
                sb.append('[').append(ref.getIndex()).append(']');
            }
        }
        return sb.isEmpty() || sb.charAt(0) == '[' ? null : sb.toString();
    }

    private static String dica(Class<?> tipo) {
        if (tipo == null) {
            return "";
        }
        if (tipo.isEnum()) {
            return " Valores aceitos: " + Arrays.stream(tipo.getEnumConstants())
                    .map(c -> ((Enum<?>) c).name())
                    .collect(Collectors.joining(", ")) + ".";
        }
        if (Number.class.isAssignableFrom(tipo) || (tipo.isPrimitive() && tipo != boolean.class && tipo != char.class)) {
            return " Esperado um número.";
        }
        if (tipo == Boolean.class || tipo == boolean.class) {
            return " Esperado true ou false.";
        }
        if (tipo == String.class) {
            return " Esperado um texto.";
        }
        return "";
    }

    @ExceptionHandler({DataIntegrityViolationException.class, ObjectOptimisticLockingFailureException.class})
    public ResponseEntity<Map<String, Object>> handleConflict(RuntimeException ex) {
        String errorId = UUID.randomUUID().toString();
        logger.warn("data_conflict errorId={} type={}", errorId, ex.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "timestamp", Instant.now().toString(),
                "errorId", errorId,
                "message", "Operação em conflito com os dados existentes. Verifique duplicidades e vínculos."
        ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgumentException(IllegalArgumentException ex) {
        String errorId = UUID.randomUUID().toString();
        logger.warn("Erro de validação [{}]: {}", errorId, ex.getMessage());

        return ResponseEntity.badRequest().body(Map.of(
                "timestamp", Instant.now().toString(),
                "errorId", errorId,
                "message", ex.getMessage()
        ));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        String mensagem = ex.getBindingResult().getFieldErrors().stream()
                .map(erro -> erro.getField() + ": " + erro.getDefaultMessage())
                .distinct()
                .collect(Collectors.joining("; "));

        return ResponseEntity.badRequest().body(Map.of(
                "timestamp", Instant.now().toString(),
                "message", mensagem.isBlank() ? "Dados inválidos" : mensagem
        ));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of(
                "timestamp", Instant.now().toString(),
                "message", ex.getReason() != null ? ex.getReason() : "Erro"
        ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpectedException(Exception ex) {
        String errorId = UUID.randomUUID().toString();
        logger.error("Erro interno [{}]", errorId, ex);

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                "timestamp", Instant.now().toString(),
                "errorId", errorId,
                "message", "Erro interno do servidor"
        ));
    }

    @ExceptionHandler(
            org.springframework.web.method.annotation
                    .MethodArgumentTypeMismatchException.class
    )
    public ResponseEntity<Map<String, Object>> handleParameterTypeMismatch(
            org.springframework.web.method.annotation
                    .MethodArgumentTypeMismatchException ex
    ) {
        return ResponseEntity.badRequest().body(
                Map.of(
                        "timestamp", Instant.now().toString(),
                        "message", "Parâmetro inválido: " + ex.getName()
                )
        );
    }
}