package fr.siamois.ui.api.openapi.v1.request;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Un champ est-il affiché sur le terrain (appli mobile, mode terrain) dans un formulaire")
public record FieldworkRequest(
        @Schema(description = "Vrai : affiché sur le terrain ; faux : masqué sur le terrain (toujours stocké et synchronisé)",
                required = true)
        Boolean fieldwork
) {
}
