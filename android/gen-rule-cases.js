// 웹 시안(index.html)의 배치 규칙 코드를 그대로 꺼내 무작위 사례의 정답을 만든다.
// Kotlin 으로 옮긴 규칙(GridRule)이 웹과 같은 결과를 내는지 GridRuleTest 가 이 파일로 확인한다.
const fs=require('fs'),path=require('path');
const html=fs.readFileSync(path.join(__dirname,'..','index.html'),'utf8');
const code=html.slice(html.indexOf("const NEXT={"),html.indexOf("let endDrag=null;"));
const api=new Function(code+';return {place,pixels,bestOrder,GAP};')();
let seed=20261126;const rnd=()=>(seed=(seed*1103515245+12345)&0x7fffffff)/0x7fffffff;
const lines=[];
for(let k=0;k<3000;k++){
  const n=2+Math.floor(rnd()*11),W=[328,360,382,411,480][Math.floor(rnd()*5)];
  const L=Array.from({length:n},(_,i)=>({id:i,size:rnd()<.55?'s':rnd()<.7?'m':'l'}));
  const it=L[Math.floor(rnd()*n)];
  // 놓는 위치: 절반은 다른 타일 자리 근처, 절반은 아무 데나
  const xy=api.pixels(L,W);let hx,hy;
  if(rnd()<.5){const o=L[Math.floor(rnd()*n)],p=xy.get(o);hx=p[0]+(rnd()-.5)*40;hy=p[1]+(rnd()-.5)*40}
  else{hx=rnd()*W*.7;hy=rnd()*(n*70)}
  hx=Math.round(hx*100)/100;hy=Math.round(hy*100)/100;
  const out=api.bestOrder(L,it,[hx,hy],W);
  const pos=api.pixels(out,W);
  lines.push([L.map(x=>x.size).join(''),it.id,hx,hy,W,out.map(x=>x.id).join(','),out.map(o=>pos.get(o).map(v=>v.toFixed(3)).join(':')).join(',')].join(' '));
}
fs.writeFileSync(path.join(__dirname,'app/src/test/resources/rule-cases.txt'),lines.join('\n')+'\n');
console.log('cases',lines.length,'GAP',api.GAP);
