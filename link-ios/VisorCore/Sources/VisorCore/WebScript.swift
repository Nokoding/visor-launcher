import Foundation

/// The two scripts that find videos, put into every frame when a page starts. They only report addresses and what a video
/// element says about itself. WebFind treats all of it as untrusted, and nothing they send can start anything.
public enum WebScript {
    /// The message handler of `watch`. It exists only in the app's own content world, so a page cannot call it.
    public static let handler = "visorFind"

    /// Runs in the page's own world, the only place where its fetch and XHR can be seen. It hands what it notes to `watch`
    /// through the document, which both worlds share.
    public static let page = """
    (function(){
    if(window.__vlh)return;
    Object.defineProperty(window,'__vlh',{value:1});
    function tell(o){try{var e=document.documentElement;e.setAttribute('data-vl-net',JSON.stringify(o));document.dispatchEvent(new Event('vl-net'));e.removeAttribute('data-vl-net');}catch(x){}}
    function note(u,t){t=String(t||'').toLowerCase();if(u&&(t.indexOf('mpegurl')>=0||t.indexOf('dash+xml')>=0||t.indexOf('video/')===0))tell({u:String(u).slice(0,4000),t:t.slice(0,60)});}
    var f=window.fetch;
    if(f)window.fetch=function(){return f.apply(this,arguments).then(function(r){try{note(r.url,r.headers.get('content-type'));}catch(x){}return r;});};
    var o=XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.send=function(){var x=this;x.addEventListener('load',function(){try{note(x.responseURL,x.getResponseHeader('content-type'));}catch(e){}});return o.apply(this,arguments);};
    var p=window.HTMLMediaElement&&window.HTMLMediaElement.prototype,k=p&&p.setMediaKeys;
    if(k)p.setMediaKeys=function(m){if(m)tell({x:1});return k.apply(this,arguments);};
    var a=navigator.requestMediaKeySystemAccess;
    if(a)navigator.requestMediaKeySystemAccess=function(){tell({k:1});return a.apply(this,arguments);};
    [window.MediaSource,window.ManagedMediaSource].forEach(function(M){
    var q=M&&M.prototype,add=q&&q.addSourceBuffer;
    if(add)q.addSourceBuffer=function(){tell({m:1});return add.apply(this,arguments);};
    });
    })();
    """

    /// Runs in the app's own world: media elements, source tags, what the page loaded, and what `page` noted.
    public static let watch = """
    (function(){
    if(window.__vlw)return;
    window.__vlw=1;
    var h=window.webkit&&window.webkit.messageHandlers&&window.webkit.messageHandlers.visorFind;
    if(!h)return;
    var queue=[],locked=false,asked=false,last='',timer=null;
    function send(o){try{var s=JSON.stringify(o);if(s.length<=60000)h.postMessage(s);}catch(e){}}
    function full(u){if(!u)return '';try{return new URL(u,document.baseURI).href.slice(0,4000);}catch(e){return '';}}
    function elements(){
    var m=[],v=document.querySelectorAll('video'),i,e,c,u;
    for(i=0;i<v.length&&i<8;i++){
    e=v[i];c=e.querySelector('source');u=e.currentSrc||e.src||(c&&c.src)||'';
    if(e.mediaKeys)locked=true;
    m.push({u:full(u),t:c&&c.type?String(c.type).slice(0,60):'',d:isFinite(e.duration)?e.duration:-1,w:e.videoWidth|0,h:e.videoHeight|0,p:!e.paused&&!e.ended});
    }
    var s=document.querySelectorAll('video source');
    for(i=0;i<s.length&&i<8;i++)m.push({u:full(s[i].src),t:String(s[i].type||'').slice(0,60),d:-1,w:0,h:0,p:false});
    return m;
    }
    function scan(){
    var m=elements(),s=JSON.stringify([m,locked,asked,location.href]);
    if(s===last||!(m.length||locked||asked))return;
    last=s;
    send({e:m,x:locked,k:asked});
    }
    function flush(){
    timer=null;
    if(queue.length)send({n:queue.splice(0,20),x:locked,k:asked});
    scan();
    if(queue.length)soon();
    }
    function soon(){if(!timer)timer=setTimeout(flush,300);}
    function push(u,t){if(queue.length<100){queue.push({u:full(u),t:t});soon();}}
    document.addEventListener('vl-net',function(){
    var d=document.documentElement.getAttribute('data-vl-net');
    if(!d||d.length>6000)return;
    var o;try{o=JSON.parse(d);}catch(e){return;}
    if(!o)return;
    if(o.x){locked=true;send({x:true});}
    if(o.k){asked=true;send({k:true});}
    if(typeof o.u==='string')push(o.u,String(o.t||'').slice(0,60));
    else soon();
    },true);
    try{new PerformanceObserver(function(l){l.getEntries().forEach(function(e){
    if(/m3u8|\\.(mpd|mp4|m4v|mov|webm)(\\?|$)/i.test(e.name))push(e.name,'');
    });}).observe({type:'resource',buffered:true});}catch(e){}
    document.addEventListener('encrypted',function(){locked=true;send({x:true});},true);
    ['play','playing','pause','loadedmetadata','durationchange','emptied'].forEach(function(n){document.addEventListener(n,soon,true);});
    setInterval(scan,1500);
    soon();
    })();
    """
}
