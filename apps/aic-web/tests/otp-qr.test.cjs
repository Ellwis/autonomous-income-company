const test = require("node:test");
const assert = require("node:assert/strict");
const React = require("react");
const { renderToStaticMarkup } = require("react-dom/server");
const { QRCodeSVG } = require("qrcode.react");

test("Google Authenticator enrollment URI renders as a scannable QR SVG", () => {
  const uri = "otpauth://totp/AIC%3Aowner%40localhost?secret=JBSWY3DPEHPK3PXP&issuer=AIC&algorithm=SHA1&digits=6&period=30";
  const markup = renderToStaticMarkup(
    React.createElement(QRCodeSVG, {
      value: uri,
      size: 256,
      level: "M",
      includeMargin: true,
      title: "Google Authenticator setup QR code",
    }),
  );

  assert.match(markup, /^<svg/);
  assert.match(markup, /viewBox=/);
  assert.match(markup, /<path/);
  assert.match(markup, /Google Authenticator setup QR code/);
});
