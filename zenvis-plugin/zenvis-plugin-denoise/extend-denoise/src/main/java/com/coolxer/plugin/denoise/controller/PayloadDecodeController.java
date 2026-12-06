package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.service.PayloadBase64Decoder;
import com.coolxer.plugin.denoise.service.PayloadBase64Decoder.DecodeRequest;
import com.coolxer.plugin.denoise.service.PayloadBase64Decoder.DecodeResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only Base64 evidence decoder for the BTW detail page.
 */
@RestController
public class PayloadDecodeController {

    private final PayloadBase64Decoder decoder;

    public PayloadDecodeController() {
        this.decoder = new PayloadBase64Decoder();
    }

    @PostMapping(path = "/payload/base64/decode", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public DecodeResponse decode(@RequestBody(required = false) DecodeRequest request) {
        return decoder.decode(request == null ? null : request.payloads());
    }
}
