// Construct-X Wallet Admin UI. Loaded as a file (CSP script-src 'self'); no inline handlers, no eval.
(function () {
    "use strict";
    document.addEventListener("click", function (event) {
        var button = event.target.closest("button[data-copy]");
        if (!button || !navigator.clipboard) {
            return;
        }
        navigator.clipboard.writeText(button.getAttribute("data-copy")).then(function () {
            var label = button.textContent;
            button.textContent = "kopiert";
            setTimeout(function () { button.textContent = label; }, 1500);
        });
    });

    // Cursor ans Ende vorbelegter Felder (z. B. DID-Präfix), damit man direkt weiterschreiben kann.
    function caretToEnd(root) {
        var input = root.querySelector && root.querySelector("input[data-caret-end]");
        if (input) {
            input.focus();
            input.setSelectionRange(input.value.length, input.value.length);
        }
    }
    // Credential Definition: Mappings nur zeigen, wenn eine Nicht-dev-Attestation gewählt ist oder das Mapping vom
    // Standard abweicht (data-keep, auch nach eigener Änderung). Ausgeblendete Felder werden trotzdem gesendet.
    function toggleMappings() {
        var fieldset = document.getElementById("mappings");
        if (!fieldset) {
            return;
        }
        var boxes = document.querySelectorAll("input[data-attestation-type]");
        var otherType = Array.prototype.some.call(boxes, function (box) {
            return box.checked && box.getAttribute("data-attestation-type") !== "dev";
        });
        var show = otherType || fieldset.hasAttribute("data-keep");
        fieldset.hidden = !show;
        var note = document.getElementById("mappings-default");
        if (note) {
            note.hidden = show;
        }
    }
    document.addEventListener("change", function (event) {
        // Sidebar-Schalter (z. B. "Super-User anzeigen"): sofort absenden.
        if (event.target.matches && event.target.matches("input[data-autosubmit]") && event.target.form) {
            event.target.form.submit();
        }
        if (event.target.matches && event.target.matches("input[data-attestation-type]")) {
            toggleMappings();
        }
        // Attestation: holder-Attestations haben keine Konfiguration.
        if (event.target.matches && event.target.matches("select[data-toggles-config]")) {
            var config = document.getElementById("attestation-config");
            if (config) {
                config.hidden = event.target.value === "holder";
            }
        }
    });
    // DID-Endpoint: Fragment der Endpoint-ID aus dem Typ ableiten (CredentialService → #credential-service; bei URIs
    // zählt das letzte Segment), solange die ID nicht von Hand geändert wurde. Leert man die ID, folgt sie wieder dem Typ.
    function endpointFragment(type) {
        var name = type.trim().split(/[\/#:]/).pop();
        return name
            .replace(/([a-z])([A-Z])/g, "$1-$2")
            .replace(/([A-Z]+)([A-Z][a-z])/g, "$1-$2")
            .replace(/[^A-Za-z0-9._~-]+/g, "-")
            .replace(/-+/g, "-")
            .replace(/^-|-$/g, "")
            .toLowerCase();
    }
    function syncEndpointId(typeInput) {
        var idInput = typeInput.form && typeInput.form.querySelector("input[data-endpoint-did]");
        if (!idInput || idInput.hasAttribute("data-manual")) {
            return;
        }
        var fragment = endpointFragment(typeInput.value);
        if (fragment) {
            idInput.value = idInput.getAttribute("data-endpoint-did") + "#" + fragment;
        }
    }

    document.addEventListener("input", function (event) {
        if (event.target.matches && event.target.matches("input[data-endpoint-type]")) {
            syncEndpointId(event.target);
        }
        if (event.target.matches && event.target.matches("input[data-endpoint-did]")) {
            if (event.target.value.trim() === "") {
                event.target.removeAttribute("data-manual");
                var typeInput = event.target.form && event.target.form.querySelector("input[data-endpoint-type]");
                if (typeInput) {
                    syncEndpointId(typeInput);
                }
            } else {
                event.target.setAttribute("data-manual", "true");
            }
        }
        var fieldset = event.target.closest && event.target.closest("#mappings");
        if (fieldset) {
            fieldset.setAttribute("data-keep", "true");
        }
    });

    document.addEventListener("DOMContentLoaded", function () { caretToEnd(document); });
    document.addEventListener("htmx:load", function (event) { caretToEnd(event.target); });
})();
