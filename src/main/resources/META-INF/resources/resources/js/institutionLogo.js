/* Organisation logo editor (settings > organisation): pick an image, drag/zoom it under a square window, and put the
   visible square (256x256 PNG, as a data URL) in the hidden field the save button posts. Nothing leaves the browser
   until the form is saved. */
(function () {
    'use strict';
    var STAGE = 240, OUT = 256;

    function init(root) {
        if (root.dataset.logoInit) return;
        root.dataset.logoInit = '1';
        var file = root.querySelector('.institution-logo-file');
        var wrap = root.querySelector('.institution-logo-stage-wrap');
        var canvas = root.querySelector('.institution-logo-stage');
        var zoom = root.querySelector('.institution-logo-zoom');
        var preview = root.querySelector('.institution-logo-preview');
        var removeBtn = root.querySelector('.institution-logo-remove');
        var dataField = root.querySelector('input[id$="logoData"]');
        var removeField = root.querySelector('input[id$="removeLogo"]');
        var ctx = canvas.getContext('2d');
        var img = null, base = 1, scale = 1, ox = 0, oy = 0, drag = null;

        var current = root.dataset.current;
        if (current) { preview.src = current; preview.hidden = false; removeBtn.hidden = false; }

        function clamp() {
            var w = img.width * base * scale, h = img.height * base * scale;
            ox = Math.min(0, Math.max(STAGE - w, ox));
            oy = Math.min(0, Math.max(STAGE - h, oy));
        }

        function paint(c, size) {
            var k = size / STAGE;
            c.clearRect(0, 0, size, size);
            c.drawImage(img, ox * k, oy * k, img.width * base * scale * k, img.height * base * scale * k);
        }

        function redraw() {
            clamp();
            paint(ctx, STAGE);
            var out = document.createElement('canvas');
            out.width = out.height = OUT;
            paint(out.getContext('2d'), OUT);
            dataField.value = out.toDataURL('image/png');
            removeField.value = 'false';
            preview.src = dataField.value;
            preview.hidden = false;
            removeBtn.hidden = false;
        }

        file.addEventListener('change', function () {
            var f = file.files && file.files[0];
            if (!f) return;
            var reader = new FileReader();
            reader.onload = function () {
                var i = new Image();
                i.onload = function () {
                    img = i;
                    base = STAGE / Math.min(i.width, i.height); // the image covers the square at zoom 1
                    scale = 1; zoom.value = 1;
                    ox = (STAGE - i.width * base) / 2;
                    oy = (STAGE - i.height * base) / 2;
                    wrap.hidden = false;
                    redraw();
                };
                i.src = reader.result;
            };
            reader.readAsDataURL(f);
        });

        zoom.addEventListener('input', function () {
            if (!img) return;
            var cx = (STAGE / 2 - ox) / (base * scale), cy = (STAGE / 2 - oy) / (base * scale);
            scale = parseFloat(zoom.value);
            ox = STAGE / 2 - cx * base * scale;
            oy = STAGE / 2 - cy * base * scale;
            redraw();
        });

        canvas.addEventListener('pointerdown', function (e) {
            if (!img) return;
            drag = {x: e.clientX, y: e.clientY, ox: ox, oy: oy};
            canvas.setPointerCapture(e.pointerId);
        });
        canvas.addEventListener('pointermove', function (e) {
            if (!drag) return;
            ox = drag.ox + (e.clientX - drag.x);
            oy = drag.oy + (e.clientY - drag.y);
            redraw();
        });
        canvas.addEventListener('pointerup', function () { drag = null; });

        removeBtn.addEventListener('click', function () {
            img = null;
            file.value = '';
            wrap.hidden = true;
            dataField.value = '';
            removeField.value = 'true';
            preview.hidden = true;
            preview.removeAttribute('src');
            removeBtn.hidden = true;
        });
    }

    function scan() {
        document.querySelectorAll('.institution-logo-editor').forEach(init);
    }
    document.addEventListener('DOMContentLoaded', scan);
    scan();
})();
