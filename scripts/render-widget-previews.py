from pathlib import Path
import argparse
import shutil
from PIL import Image,ImageDraw,ImageFont
out=Path(__file__).resolve().parents[1]/'app/src/main/res/drawable-nodpi';out.mkdir(exist_ok=True)
def font(n,bold=False):return ImageFont.truetype('C:/Windows/Fonts/msyh'+('bd' if bold else '')+'.ttc',n)
parser=argparse.ArgumentParser()
parser.add_argument('kinds',nargs='*',choices=['course_day','course_week','agenda_day','agenda_week'])
parser.add_argument('--native-week', type=Path, help='Android native weekly preview exported by TimeWidget23Test')
args=parser.parse_args()
for kind in (args.kinds or ['course_day','course_week','agenda_day','agenda_week']):
 if kind=='course_week':
  if args.native_week: shutil.copyfile(args.native_week,out/'preview_course_week.png')
  else: print('Weekly preview uses the Android renderer; pass --native-week to update its exported image.')
  continue
 im=Image.new('RGBA',(560,700),(0,0,0,0));d=ImageDraw.Draw(im)
 d.rounded_rectangle((8,8,552,692),radius=44,fill=(255,255,255,235),outline=(255,255,255,250),width=2)
 d.text((36,32),'11月29日 周日' if kind.startswith('course_') else '11月28日 周六',font=font(31,True),fill='#17191E');d.text((36,80),'本周' if 'week' in kind else '今天',font=font(20),fill='#777A80')
 d.ellipse((478,36,520,78),fill='#E2E3E5');d.line((489,57,509,57),fill='#17191E',width=3);d.line((499,47,499,67),fill='#17191E',width=3)
 isagenda='agenda' in kind
 rows=[('09:30','09:30 - 10:30','小组进度会','#DDEBF6','#348FD7',isagenda),('12:00','12:00 - 13:00','午餐：与同学碰面','#F7E9D9','#F1A13A',False),('14:30','14:30 - 16:00','研究生课程','#F0DDDF','#ED555D',False)] if isagenda else [('08:00','08:00 - 09:50','矩阵理论 @D200','#DDE7FA','#698EE5',False),('10:10','10:10 - 12:00','最优控制与状态估计','#DDF3F1','#4EBFBA',False),('13:30','13:30 - 15:20','学术英语 @E413','#FFF0D7','#E6AE47',False)]
 if kind=='agenda_week':d.text((36,120),'周一 · 11月23日',font=font(18,True),fill='#777A80')
 d.line((110,169,110,509),fill='#D2D4D8',width=3)
 for i,(time,ran,title,bg,bar,done) in enumerate(rows):
  y=156+i*120;d.text((30,y+16),time,font=font(18),fill='#34363B');d.rounded_rectangle((128,y,522,y+102),radius=18,fill=bg);d.rounded_rectangle((141,y+14,147,y+88),radius=3,fill=bar)
  fg='#92979E' if done else '#17191E';
  if isagenda:d.text((161,y+17),ran,font=font(19),fill=fg);d.text((161,y+48),title,font=font(23,True),fill=fg)
  else:d.text((161,y+16),title,font=font(22,True),fill=fg);d.text((161,y+58),'第 '+str(i*2+1)+'–'+str(i*2+2)+' 节 · 教学楼',font=font(18),fill='#687286')
  if done:
   d.line((161,y+31,318,y+31),fill=fg,width=2);d.line((161,y+68,320,y+68),fill=fg,width=2)
  if isagenda:
   d.ellipse((476,y+34,506,y+64),fill='#1684DC' if done else None,outline=None if done else '#B6B8BC',width=2)
   if done:d.line((483,y+49,490,y+55,500,y+42),fill='white',width=3)
 d.line((36,544,524,544),fill='#D5D7DA',width=1);d.text((36,573),'明天\n下个行程',font=font(25,True),fill='#17191E',spacing=4)
 for i,c in enumerate('一二三四五六日'):d.text((282+i*33,561),c,font=font(16),fill='#34363B')
 # November 2026 starts on Sunday.
 for day in range(1,31):
  idx=6+day-1;x=282+(idx%7)*33;y=586+(idx//7)*17
  if day==28:d.ellipse((x-3,y-1,x+22,y+20),fill='#FF375F')
  d.text((x,y),str(day),font=font(14),fill='white' if day==28 else '#34363B')
 im.save(out/('preview_'+kind+'.png'))
