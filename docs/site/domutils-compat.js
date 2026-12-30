'use strict'

// domutils 4 (the only patched line) no longer re-exports isTag, which @antora/lunr-extension
// takes from htmlparser2's DomUtils. Must load before that extension. Remove this file and the
// domutils override in package.json once lunr-extension supports a newer htmlparser2.
const { DomUtils } = require('htmlparser2')

DomUtils.isTag ??= require('domhandler').isTag

module.exports.register = () => {}
